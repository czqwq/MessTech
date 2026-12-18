package com.colossalchest2.client;


import java.util.Calendar;
import java.util.Locale;

import com.colossalchest2.ChestGui;
import com.colossalchest2.ChestTile;
import com.colossalchest2.ColossalChests;
import com.colossalchest2.CoreTile;
import com.colossalchest2.MiniTile;
import com.colossalchest2.Shape;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.model.ModelChest;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.IBlockAccess;
import net.minecraftforge.common.util.ForgeDirection;

import com.colossalchest2.ColossalChests.Part;
import com.colossalchest2.ColossalChests.Tier;
import com.colossalchest2.storage.DisplayStats;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;

import static org.lwjgl.opengl.GL11.GL_ALL_ATTRIB_BITS;
import static org.lwjgl.opengl.GL11.GL_ALPHA_TEST;
import static org.lwjgl.opengl.GL11.GL_CULL_FACE;
import static org.lwjgl.opengl.GL11.GL_LIGHTING;
import static org.lwjgl.opengl.GL11.GL_NORMALIZE;
import static org.lwjgl.opengl.GL11.glColor4f;
import static org.lwjgl.opengl.GL11.glDisable;
import static org.lwjgl.opengl.GL11.glEnable;
import static org.lwjgl.opengl.GL11.glPopAttrib;
import static org.lwjgl.opengl.GL11.glPopMatrix;
import static org.lwjgl.opengl.GL11.glPushAttrib;
import static org.lwjgl.opengl.GL11.glPushMatrix;
import static org.lwjgl.opengl.GL11.glRotatef;
import static org.lwjgl.opengl.GL11.glScaled;
import static org.lwjgl.opengl.GL11.glTranslated;

final class ChestRenderer extends TileEntitySpecialRenderer implements ISimpleBlockRenderingHandler {

    private final int id;
    private final ModelChest model = new ModelChest();
    private final RenderItem items = new RenderItem();
    private final RenderBlocks frameBlocks = new RenderBlocks();
    private final java.util.Map<Tier, ResourceLocation> skins = new java.util.HashMap<>();

    ChestRenderer(int id) {
        this.id = id;
        Calendar date = Calendar.getInstance();
        boolean holiday = date.get(Calendar.MONTH) == Calendar.DECEMBER && date.get(Calendar.DATE) >= 24
            && date.get(Calendar.DATE) <= 26;
        for (Tier tier : Tier.values()) {
            skins.put(
                tier,
                tier == Tier.WOOD
                    ? new ResourceLocation("textures/entity/chest/" + (holiday ? "christmas" : "normal") + ".png")
                    : new ResourceLocation(
                        tier.id.getResourceDomain(),
                        "textures/entity/chest/" + tier.key() + ".png"));
        }
    }

    public int getRenderId() {
        return id;
    }

    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z, Block block, int modelId,
        RenderBlocks rb) {
        if (block == Part.MINI.block || world.getTileEntity(x, y, z) instanceof ChestTile tile && tile.renderedByCore())
            return false;
        return rb.renderStandardBlock(block, x, y, z);
    }

    public void renderInventoryBlock(Block block, int meta, int modelId, RenderBlocks rb) {
        glPushMatrix();
        if (block == Part.MINI.block) {
            glPushAttrib(GL_ALL_ATTRIB_BITS);
            glTranslated(0, -.28, 0);
            body(Tier.WOOD, 3, .65, 0);
            glPopAttrib();
        } else {
            glTranslated(-.5, -.5, -.5);
            rb.setRenderBounds(0, 0, 0, 1, 1, 1);
            Tessellator t = Tessellator.instance;
            for (int i = 0; i < 6; i++) {
                ForgeDirection d = ForgeDirection.getOrientation(i);
                IIcon icon = block.getIcon(i, meta);
                t.startDrawingQuads();
                t.setNormal(d.offsetX, d.offsetY, d.offsetZ);
                switch (i) {
                    case 0 -> rb.renderFaceYNeg(block, 0, 0, 0, icon);
                    case 1 -> rb.renderFaceYPos(block, 0, 0, 0, icon);
                    case 2 -> rb.renderFaceZNeg(block, 0, 0, 0, icon);
                    case 3 -> rb.renderFaceZPos(block, 0, 0, 0, icon);
                    case 4 -> rb.renderFaceXNeg(block, 0, 0, 0, icon);
                    case 5 -> rb.renderFaceXPos(block, 0, 0, 0, icon);
                }
                t.draw();
            }
        }
        glPopMatrix();
    }

    private static float yaw(int face) {
        return switch (face) {
            case 2 -> 180;
            case 4 -> -90;
            case 5 -> 90;
            default -> 0;
        };
    }

    private static float angle(float last, float current, float partial) {
        float closed = 1 - last - (current - last) * partial;
        return -90 * (1 - closed * closed * closed);
    }

    private void body(Tier tier, int face, double scale, float angle) {
        bindTexture(skins.get(tier));
        glPushMatrix();
        glRotatef(yaw(face), 0, 1, 0);
        glScaled(scale, -scale, -scale);
        glTranslated(-.5, -1, -.5);
        model.chestLid.rotateAngleX = (float) Math.toRadians(angle);
        model.renderAll();
        glPopMatrix();
    }

    private static int exteriorLight(TileEntity te) {
        int x = te.xCoord, y = te.yCoord + 1, z = te.zCoord;
        if (te instanceof CoreTile core && core.shape != null) {
            Shape s = core.shape;
            ForgeDirection front = ForgeDirection.getOrientation(core.facing);
            int center = s.size() / 2;
            x = s.x() + (front.offsetX == 0 ? center : front.offsetX < 0 ? -1 : s.size());
            z = s.z() + (front.offsetZ == 0 ? center : front.offsetZ < 0 ? -1 : s.size());
            y = s.y() + center;
        }
        return te.getWorldObj()
            .getLightBrightnessForSkyBlocks(x, y, z, 0);
    }

    @Override
    public void renderTileEntityAt(TileEntity te, double x, double y, double z, float partial) {
        glPushMatrix();
        glPushAttrib(GL_ALL_ATTRIB_BITS);
        try {
            glColor4f(1, 1, 1, 1);
            glEnable(GL_NORMALIZE);
            int light = exteriorLight(te);
            net.minecraft.client.renderer.OpenGlHelper.setLightmapTextureCoords(
                net.minecraft.client.renderer.OpenGlHelper.lightmapTexUnit,
                light & 65535,
                light >>> 16);
            glTranslated(x, y, z);
            if (te instanceof MiniTile mini) {
                glTranslated(.5, 0, .5);
                body(Tier.WOOD, te.getBlockMetadata(), .3375, angle(mini.lastLid, mini.lid, partial));
            } else if (te instanceof CoreTile core && core.shape != null) {
                Shape s = core.shape;
                float rotation = angle(core.lastLid, core.lid, partial);
                glTranslated(s.x() - te.xCoord + s.size() / 2D, s.y() - te.yCoord, s.z() - te.zCoord + s.size() / 2D);
                body(core.block().tier, core.facing, s.size() * 16D / 14D, rotation);
                glDisable(GL_LIGHTING);
                glDisable(GL_CULL_FACE);
                glEnable(GL_ALPHA_TEST);
                for (int packed : core.decorations) {
                    int i = s.x() + (packed >> 8), j = s.y() + (packed >> 4 & 15), k = s.z() + (packed & 15);
                    if (!te.getWorldObj()
                        .blockExists(i, j, k)
                        || !(te.getWorldObj()
                            .getTileEntity(i, j, k) instanceof ChestTile tile))
                        continue;
                    glPushMatrix();
                    if (j + .5 - s.y() > s.size() * 9D / 14D) {
                        glRotatef(yaw(core.facing), 0, 1, 0);
                        glTranslated(0, s.size() * 9D / 14D, -s.size() / 2D);
                        glRotatef(rotation, 1, 0, 0);
                        glTranslated(0, -s.size() * 9D / 14D, s.size() / 2D);
                        glRotatef(-yaw(core.facing), 0, 1, 0);
                    }
                    glTranslated(i + .5 - s.x() - s.size() / 2D, j + .5 - s.y(), k + .5 - s.z() - s.size() / 2D);
                    for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) {
                        if (!s.outside(i + d.offsetX, j + d.offsetY, k + d.offsetZ)) continue;
                        glPushMatrix();
                        glRotatef(yaw(d.offsetY == 0 ? d.ordinal() : core.facing), 0, 1, 0);
                        glRotatef(-90 * d.offsetY, 1, 0, 0);
                        double dist = Math.sqrt(tile.getDistanceFrom(te.xCoord - x, te.yCoord - y, te.zCoord - z));
                        glTranslated(-.5, .5, .5 + Math.max(.001, dist / 2048));
                        glScaled(1D / 64, -1D / 64, .00001);
                        overlay(core, tile, d.ordinal());
                        glPopMatrix();
                    }
                    glPopMatrix();
                }
            }
        } finally {
            glPopAttrib();
            glPopMatrix();
        }
    }

    private void overlay(CoreTile core, ChestTile tile, int side) {
        Minecraft mc = Minecraft.getMinecraft();
        Part part = tile.block().part;
        if (part != Part.DISPLAY || !tile.enabled(side, 0)) {
            if (mc.thePlayer.isSneaking()) {
                if (tile.block() instanceof com.colossalchest2.api.block.ChestMemberBlock addon) {
                    ResourceLocation icon = addon.texture;
                    sprite(icon.getResourceDomain(), "blocks/" + icon.getResourcePath(), 12, 12, 40);
                } else if (part == Part.CORE) sprite(
                    core.block().tier.id.getResourceDomain(),
                    "blocks/chest_core_" + core.block().tier.key(),
                    20,
                    20,
                    24);
                else if (part.functional()) sprite(
                    "blocks/chest_wall_" + part.name()
                        .toLowerCase(Locale.ROOT) + "_icon",
                    12,
                    12,
                    40);
            }
            return;
        }
        sprite(core.block().tier.id.getResourceDomain(), "blocks/chest_wall_" + core.block().tier.key(), 0, 0, 64);
        sprite("blocks/display_panel", 0, 0, 64);
        ItemStack item = tile.filters[side];
        if (item == null) return;
        DisplayStats stats = tile.stats[side];
        FontRenderer font = mc.fontRenderer;
        glPushMatrix();
        glPushAttrib(GL_ALL_ATTRIB_BITS);
        try {
            Block block = Block.getBlockFromItem(item.getItem());
            if (ColossalChests.displayItemFrameStyle && item.getItemSpriteNumber() == 0
                && block != null
                && RenderBlocks.renderItemIn3d(block.getRenderType())) {
                mc.getTextureManager()
                    .bindTexture(net.minecraft.client.renderer.texture.TextureMap.locationBlocksTexture);
                glTranslated(32, 27, 200);
                glScaled(28, -28, 28);
                glDisable(GL_LIGHTING);
                frameBlocks.renderBlockAsItem(block, item.getItemDamage(), 1);
            } else {
                glTranslated(17, 12, 200);
                glScaled(1.875, 1.875, 1);
                items.renderItemAndEffectIntoGUI(font, mc.getTextureManager(), item, 0, 0);
            }
        } finally {
            glPopAttrib();
            glPopMatrix();
        }
        glTranslated(0, 0, 500);
        glDisable(GL_LIGHTING);
        if (tile.enabled(side, 1)) {
            String count = ChestGui.compact(stats.count());
            font.drawStringWithShadow(count, 32 - font.getStringWidth(count) / 2, 42, 0xffffff);
        }
        if (tile.enabled(side, 2)) {
            float fill = stats.getFillLevel();
            net.minecraft.client.gui.Gui.drawRect(12, 53, 52, 56, 0xff101010);
            net.minecraft.client.gui.Gui
                .drawRect(12, 53, 12 + Math.round(40 * fill), 56, fill >= 1 ? 0xffd04030 : 0xff40c040);
        }
        if (tile.enabled(side, 3)) {
            int pos = 48;
            if (stats.locked()) {
                sprite("items/upgrade_lock", pos, 6, 10);
                pos -= 10;
            }
            if (stats.voided()) {
                sprite("items/upgrade_void", pos, 6, 10);
                pos -= 10;
            }
            if (stats.compressed()) sprite("items/upgrade_compression", pos, 6, 10);
        }
    }

    private void sprite(String path, int x, int y, int size) {
        sprite(ColossalChests.ID, path, x, y, size);
    }

    private void sprite(String domain, String path, int x, int y, int size) {
        bindTexture(new ResourceLocation(domain, "textures/" + path + ".png"));
        glColor4f(1, 1, 1, 1);
        glTranslated(0, 0, 100);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.addVertexWithUV(x, y, 0, 0, 0);
        t.addVertexWithUV(x, y + size, 0, 0, 1);
        t.addVertexWithUV(x + size, y + size, 0, 1, 1);
        t.addVertexWithUV(x + size, y, 0, 1, 0);
        t.draw();
    }
}
