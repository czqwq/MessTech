package com.MessTech.client.render;

import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.WorldEvent;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import tectech.thing.block.TileEntityEyeOfHarmony;

/** Use TecTech's registered renderer with a client-only tile. No render block or remote chunk ticket is needed. */
@SideOnly(Side.CLIENT)
public final class MTTardisRenderer {

    private static final ResourceLocation SIGN = new ResourceLocation("messtech", "textures/tardis/sign.png");
    private static final ResourceLocation PLAQUE = new ResourceLocation("messtech", "textures/tardis/plaque.png");
    private static final Map<IGregTechTileEntity, Display> ACTIVE = new WeakHashMap<>();

    private record Display(int depth, int rise, TileEntityEyeOfHarmony eye) {}

    public static void init() {
        MinecraftForge.EVENT_BUS.register(new MTTardisRenderer());
    }

    public static void update(IGregTechTileEntity tile, byte value, int depth, int rise) {
        if ((value & 0x10) == 0) {
            ACTIVE.remove(tile);
            return;
        }
        int tier = (value & 15) - 1;
        TileEntityEyeOfHarmony eye = null;
        if (tier >= 0 && tier <= 9) {
            eye = new TileEntityEyeOfHarmony();
            eye.setWorldObj(tile.getWorld());
            eye.setTier(tier);
            eye.setStarSize(0.4 + Math.min(8, tier) / 8.0);
        }
        ACTIVE.put(tile, new Display(depth, rise, eye));
    }

    @SubscribeEvent
    public void unload(WorldEvent.Unload event) {
        if (event.world.isRemote) ACTIVE.clear();
    }

    @SubscribeEvent
    public void render(RenderWorldLastEvent event) {
        if (ACTIVE.isEmpty()) return;
        World world = Minecraft.getMinecraft().theWorld;
        if (world == null) return;
        ACTIVE.entrySet()
            .removeIf(entry -> {
                IGregTechTileEntity tile = entry.getKey();
                return tile == null || tile.isDead()
                    || tile.getWorld() != world
                    || !world.blockExists(tile.getXCoord(), tile.getYCoord(), tile.getZCoord())
                    || world.getTileEntity(tile.getXCoord(), tile.getYCoord(), tile.getZCoord()) != tile;
            });
        for (var entry : ACTIVE.entrySet()) {
            IGregTechTileEntity tile = entry.getKey();
            if (tile == null) continue;
            Display display = entry.getValue();
            ForgeDirection front = tile.getFrontFacing();
            if (front.offsetY != 0 || front == ForgeDirection.UNKNOWN) continue;
            int x = tile.getXCoord() - display.depth * front.offsetX;
            int y = tile.getYCoord() + display.rise;
            int z = tile.getZCoord() - display.depth * front.offsetZ;
            drawSigns(
                x - RenderManager.renderPosX,
                y - RenderManager.renderPosY,
                z - RenderManager.renderPosZ,
                front,
                display.depth == 41);
            TileEntityEyeOfHarmony eye = display.eye;
            if (eye == null) continue;
            eye.xCoord = x;
            eye.yCoord = y;
            eye.zCoord = z;
            TileEntityRendererDispatcher.instance.renderTileEntityAt(
                eye,
                eye.xCoord - RenderManager.renderPosX,
                eye.yCoord - RenderManager.renderPosY,
                eye.zCoord - RenderManager.renderPosZ,
                event.partialTicks);
        }
    }

    // Positions relative to the rotor centre, matching overlays() in docs/tardis/preview.html.
    public static void drawSigns(double x, double y, double z, ForgeDirection front, boolean standard) {
        GL11.glPushMatrix();
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_CURRENT_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_TEXTURE_BIT);
        try {
            GL11.glTranslated(x + 0.5, y + 0.5, z + 0.5);
            GL11.glRotated(Math.toDegrees(Math.atan2(front.offsetX, front.offsetZ)), 0, 1, 0);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1, 1, 1, 1);
            Minecraft.getMinecraft()
                .getTextureManager()
                .bindTexture(SIGN);
            for (int i = 0; i < 4; i++) {
                if (standard) face(0, 54, 36.54, 59, 7.8);
                else face(0, 83, 54.54, 89, 11.8);
                GL11.glRotatef(90, 0, 1, 0);
            }
            Minecraft.getMinecraft()
                .getTextureManager()
                .bindTexture(PLAQUE);
            if (standard) face(-15, 7, 35.54, 23.8 * 2 / 3, 24.8 * 2 / 3);
            else face(-22.5, 11, 53.54, 23.8, 24.8);
        } finally {
            GL11.glPopAttrib();
            GL11.glPopMatrix();
        }
    }

    private static void face(double x, double y, double z, double width, double height) {
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setBrightness(0xF000F0);
        t.addVertexWithUV(x - width / 2, y - height / 2, z, 0, 1);
        t.addVertexWithUV(x + width / 2, y - height / 2, z, 1, 1);
        t.addVertexWithUV(x + width / 2, y + height / 2, z, 1, 0);
        t.addVertexWithUV(x - width / 2, y + height / 2, z, 0, 0);
        t.draw();
    }
}
