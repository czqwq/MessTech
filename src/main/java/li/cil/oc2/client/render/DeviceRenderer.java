/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.render;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import li.cil.oc2.Content;
import li.cil.oc2.block.DeviceOrientation;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.bus.BusCable;
import li.cil.oc2.client.projector.ProjectorRenderer;
import li.cil.oc2.client.terminal.TerminalRenderer;
import li.cil.oc2.net.Packets;

/** Dynamic layers only. Geometry for the casing, including the unlit screen, belongs to the chunk. */
final class DeviceRenderer extends TileEntitySpecialRenderer {

    private static final ResourceLocation POWER = overlay("power");
    private static final ResourceLocation STATUS = overlay("status");
    private static final ResourceLocation SCREEN = overlay("terminal");
    private static final ResourceLocation CHARGER = overlay("charger_glow");
    private final ItemStack floppy = Content.stack("floppy");
    private final ItemStack flashMemory = Content.stack("flash_memory");

    private static ResourceLocation overlay(String name) {
        return new ResourceLocation("oc2", "textures/blocks/overlay/" + name + ".png");
    }

    @Override
    public void renderTileEntityAt(TileEntity entity, double x, double y, double z, float partialTicks) {
        if (!(entity instanceof DeviceTile tile) || tile.getWorldObj() == null || tile.isInvalid()) return;
        String kind = tile.kind();
        switch (kind) {
            case "projector" -> {
                ProjectorRenderer.render(tile, x, y, z, partialTicks);
                return;
            }
            case "network_connector" -> {
                NetworkCableRenderer.render(tile, x, y, z, partialTicks);
                return;
            }
            case "bus_cable" -> {
                if (!targeted(tile)) return;
            }
            case "charger" -> {
                if (!tile.active()) return;
            }
            case "disk_drive", "flash_drive" -> {
                if (!tile.active() && tile.driveInventory()
                    .getStackInSlot(0) == null) return;
            }
            case "terminal", "computer" -> {
                ForgeDirection n = tile.facing();
                if (n.offsetX * (x + 0.5) + n.offsetY * (y + 0.5) + n.offsetZ * (z + 0.5) >= 0) return;
                if ("computer".equals(kind) && !tile.active()
                    && !tile.data()
                        .hasKey("oc2Error"))
                    return;
            }
            default -> {
                return;
            }
        }

        float oldX = OpenGlHelper.lastBrightnessX;
        float oldY = OpenGlHelper.lastBrightnessY;
        GL11.glPushMatrix();
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_TEXTURE_BIT
                | GL11.GL_CURRENT_BIT
                | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_DEPTH_BUFFER_BIT);
        try {
            GL11.glTranslated(x, y, z);
            GL11.glColor4f(1, 1, 1, 1);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.1f);
            if ("disk_drive".equals(kind) || "flash_drive".equals(kind)) {
                media(tile, "flash_drive".equals(kind));
                return;
            }
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            switch (kind) {
                case "bus_cable" -> label(tile);
                case "charger" -> charger(
                    tile.getWorldObj()
                        .getTotalWorldTime(),
                    partialTicks);
                default -> screen(tile, "terminal".equals(kind), x, y, z);
            }
        } finally {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, oldX, oldY);
            GL11.glPopAttrib();
            GL11.glPopMatrix();
        }
    }

    private static void orient(DeviceTile tile) {
        int meta = tile.getBlockMetadata();
        GL11.glTranslatef(0.5f, 0.5f, 0.5f);
        GL11.glRotatef(-DeviceOrientation.rotationY(tile.kind(), meta), 0, 1, 0);
        GL11.glRotatef(-DeviceOrientation.rotationX(tile.kind(), meta), 1, 0, 0);
        GL11.glTranslatef(-0.5f, -0.5f, -0.5f);
    }

    private void screen(DeviceTile tile, boolean remote, double x, double y, double z) {
        double distance = (x + 0.5) * (x + 0.5) + (y + 0.5) * (y + 0.5) + (z + 0.5) * (z + 0.5);
        orient(tile);
        // Pixel coordinates, origin at the top left of the front bezel, Z positive towards the camera.
        GL11.glTranslatef(1, 1, remote ? 10 / 16f : 0);
        GL11.glScalef(-1 / 16f, -1 / 16f, -1 / 16f);
        GL11.glTranslatef(0, 0, -0.9f);
        String error = tile.data()
            .getString("oc2Error");
        if (remote || tile.active()) {
            if (distance < 6 * 6) {
                float height = 7 * 0.95f;
                float width = height * 5 / 3;
                TerminalRenderer.draw(Packets.screen(tile), 8 - width / 2, 5.5f - height / 2, width, height);
            } else {
                flatOverlay(SCREEN);
            }
        } else if (!error.isEmpty() && distance < 12 * 12) {
            GL11.glPushMatrix();
            try {
                GL11.glTranslatef(3, 3, 0);
                GL11.glScalef(0.1f, 0.1f, 0.1f);
                FontRenderer font = Minecraft.getMinecraft().fontRenderer;
                List<String> lines = font.listFormattedStringToWidth(StatCollector.translateToLocal(error), 100);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    int left = lines.size() == 1 ? (100 - font.getStringWidth(line)) / 2 : 0;
                    font.drawString(line, left, i * font.FONT_HEIGHT, 0xFFEE3322);
                }
            } finally {
                GL11.glPopMatrix();
            }
        }
        GL11.glTranslatef(0, 0, 0.8f);
        if (tile.active()) flatOverlay(POWER);
        long frameError = tile.data()
            .getLong("oc2FrameError");
        long dt = tile.getWorldObj()
            .getTotalWorldTime() - frameError;
        if (remote ? frameError != 0 && dt >= 0 && dt <= 2 : statusVisible(error, System.currentTimeMillis())) {
            flatOverlay(STATUS);
        }
    }

    static boolean statusVisible(String error, long timeMillis) {
        // Different blink intervals let players diagnose bus faults from outside the GUI.
        return switch (error) {
            case "gui.oc2.computer.bus_state.too_complex" -> timeMillis / 1000 % 2 == 1;
            case "gui.oc2.computer.bus_state.multiple_controllers" -> timeMillis / 250 % 2 == 1;
            default -> !error.isEmpty();
        };
    }

    private void flatOverlay(ResourceLocation image) {
        bindTexture(image);
        GL11.glColor4f(1, 1, 1, 1);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.addVertexWithUV(0, 0, 0, 0, 0);
        t.addVertexWithUV(0, 16, 0, 0, 1);
        t.addVertexWithUV(16, 16, 0, 1, 1);
        t.addVertexWithUV(16, 0, 0, 1, 0);
        t.draw();
    }

    private void charger(long ticks, float partialTicks) {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        float pulse = Glow.pulse(ticks, partialTicks);
        Glow.box(0.5f / 16, 12f / 16, 15.5f / 16, 15.5f / 16, 1, 0.8f + 0.2f * pulse, 0.3f + 0.4f * pulse);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glTranslatef(0.5f, 1.1f, 0.5f);
        bindTexture(CHARGER);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        for (int i = 0; i < 3; i++) {
            double progress = (1 + Math.sin((ticks + (double) partialTicks) * 0.015 + Math.PI * 2 * i / 3)) / 2;
            double y = progress * 0.5;
            double w = 0.3 + 0.1 * progress;
            t.addVertexWithUV(-w, y, -w, 0, 0);
            t.addVertexWithUV(-w, y, w, 0, 1);
            t.addVertexWithUV(w, y, w, 1, 1);
            t.addVertexWithUV(w, y, -w, 1, 0);
        }
        t.draw();
    }

    private void media(DeviceTile tile, boolean flash) {
        String id = flash ? "flash_memory" : "floppy";
        ItemStack stack = tile.driveInventory()
            .getStackInSlot(0);
        if (!id.equals(Content.id(stack))) stack = flash ? flashMemory : floppy;
        Item item = stack.getItem();
        ForgeDirection n = tile.facing();
        orient(tile);
        int x = tile.xCoord + n.offsetX;
        int y = tile.yCoord + n.offsetY;
        int z = tile.zCoord + n.offsetZ;
        if (tile.getWorldObj()
            .blockExists(x, y, z)) {
            int light = tile.getWorldObj()
                .getLightBrightnessForSkyBlocks(x, y, z, 0);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, light & 0xFFFF, light >>> 16);
        }
        GL11.glTranslatef(0.5f, 10.5f / 16, flash ? 9f / 16 : 0.2375f);
        if (!flash) GL11.glRotatef(180, 0, 1, 0);
        GL11.glRotatef(flash ? 90 : -90, 1, 0, 0);
        float scale = flash ? 6f / 16 : 0.55f;
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glScalef(scale, scale, scale);
        GL11.glTranslatef(-0.5f, -0.5f, 1f / 32);
        bindTexture(TextureMap.locationItemsTexture);
        int passes = item.getRenderPasses(stack.getItemDamage());
        for (int i = 0; i < passes; i++) {
            IIcon icon = item.getIcon(stack, i);
            if (icon == null) continue;
            int color = i == 1 && tile.data()
                .hasKey("oc2MediaTint", 3) ? tile.data()
                    .getInteger("oc2MediaTint") : item.getColorFromItemStack(stack, i);
            GL11.glColor4f((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, 1);
            // Give the tint layer a tiny additional thickness on both sides.
            if (i != 0) GL11.glTranslatef(0, 0, 0.001f);
            ItemRenderer.renderItemIn2D(
                Tessellator.instance,
                icon.getMaxU(),
                icon.getMinV(),
                icon.getMinU(),
                icon.getMaxV(),
                icon.getIconWidth(),
                icon.getIconHeight(),
                1f / 16 + 0.002f * i);
        }
    }

    private static boolean targeted(DeviceTile tile) {
        Minecraft mc = Minecraft.getMinecraft();
        MovingObjectPosition hit = mc.objectMouseOver;
        return hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
            && hit.hitVec != null
            && hit.blockX == tile.xCoord
            && hit.blockY == tile.yCoord
            && hit.blockZ == tile.zCoord
            && mc.thePlayer != null
            && Content.isWrench(mc.thePlayer.getHeldItem());
    }

    private static void label(DeviceTile tile) {
        Minecraft mc = Minecraft.getMinecraft();
        MovingObjectPosition hit = mc.objectMouseOver;
        ForgeDirection side = BusCable.hit(
            ForgeDirection.getOrientation(hit.sideHit),
            hit.hitVec.xCoord - tile.xCoord,
            hit.hitVec.yCoord - tile.yCoord,
            hit.hitVec.zCoord - tile.zCoord);
        String name = BusCable.name(tile, side);
        if (name.isEmpty()) return;
        GL11.glTranslatef(
            0.5f + side.offsetX * 0.5f,
            side == ForgeDirection.DOWN ? -0.5f : 1 + side.offsetY * 0.5f,
            0.5f + side.offsetZ * 0.5f);
        GL11.glRotatef(-RenderManager.instance.playerViewY, 0, 1, 0);
        GL11.glRotatef(RenderManager.instance.playerViewX, 1, 0, 0);
        GL11.glScalef(-0.025f, -0.025f, 0.025f);
        FontRenderer font = mc.fontRenderer;
        int halfWidth = font.getStringWidth(name) / 2;
        // Wall-mounted plugs can have their label inside the attached block. Follow vanilla's
        // nameplate rendering: a dim pass through the wall, then an opaque pass where visible.
        GL11.glDepthMask(false);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setColorRGBA_I(0, 64);
        t.addVertex(-halfWidth - 1, -1, 0);
        t.addVertex(-halfWidth - 1, font.FONT_HEIGHT, 0);
        t.addVertex(halfWidth + 1, font.FONT_HEIGHT, 0);
        t.addVertex(halfWidth + 1, -1, 0);
        t.draw();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        font.drawString(name, -halfWidth, 0, 0x20FFFFFF);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        font.drawString(name, -halfWidth, 0, 0xFFFFFFFF);
    }
}
