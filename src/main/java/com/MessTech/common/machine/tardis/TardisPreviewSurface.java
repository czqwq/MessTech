package com.MessTech.common.machine.tardis;

import static com.MessTech.common.machine.tardis.TardisBlueprint.CONTROLLER;

import java.nio.ByteBuffer;

import net.minecraft.util.IIcon;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.LongCollection;

/** Cached textured rectangles in block-atlas coordinates. No GL objects survive closing the preview. */
@SideOnly(Side.CLIENT)
final class TardisPreviewSurface {

    private static final int STRIDE = 24; // T2F_C4UB_V3F
    private static final float[] SHADE = { 0.55F, 1, 0.85F, 0.85F, 0.7F, 0.7F };
    private final ByteBuffer[] buffers = new ByteBuffer[CONTROLLER];

    TardisPreviewSurface(TardisPreviewMesh mesh) {
        IIcon[] icons = new IIcon[6];
        for (int id = 1; id < CONTROLLER; id++) {
            var faces = mesh.faces[id];
            if (faces.isEmpty()) continue;
            var material = TardisMaterial.get(id);
            for (int side = 0; side < 6; side++) {
                icons[side] = material.block()
                    .getIcon(side, material.meta());
            }
            int color = material.block()
                .getRenderColor(material.meta());
            ByteBuffer buffer = BufferUtils.createByteBuffer(faces.size() * 4 * STRIDE);
            for (int i = 0; i < faces.size(); i++) {
                long face = faces.getLong(i);
                int side = (int) (face >>> 30) & 7;
                int width = (int) (face >>> 33) & 31;
                int height = (int) (face >>> 38);
                int x = (int) face & 2047;
                int y = (int) (face >>> 22) & 255;
                int z = (int) (face >>> 11) & 2047;
                IIcon icon = icons[side];
                if (icon == null) continue;
                for (int corner = 0; corner < 4; corner++) {
                    boolean right = corner == 1 || corner == 2;
                    boolean top = corner >= 2;
                    int u = right ^ (side == 2 || side == 5) ? width : 0;
                    int v = top ^ (side == 1) ? height : 0;
                    buffer.putFloat(right ? icon.getMaxU() : icon.getMinU());
                    buffer.putFloat(top ? icon.getMinV() : icon.getMaxV());
                    buffer.put((byte) ((color >> 16 & 255) * SHADE[side]));
                    buffer.put((byte) ((color >> 8 & 255) * SHADE[side]));
                    buffer.put((byte) ((color & 255) * SHADE[side]));
                    buffer.put((byte) 255);
                    buffer.putFloat(x + (side >= 4 ? side & 1 : u));
                    buffer.putFloat(y + (side < 2 ? side : v));
                    buffer.putFloat(z + (side < 2 ? v : side < 4 ? side & 1 : u));
                }
            }
            buffer.flip();
            buffers[id] = buffer;
        }
    }

    void draw(TardisLayout layout, long[] samples, LongCollection visible, boolean transparent) {
        GL11.glPushMatrix();
        GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
        try {
            int radius = layout.plan().radius;
            GL11.glTranslatef(layout.centerX() - radius, layout.floor(), layout.centerZ() - radius);
            GL13.glClientActiveTexture(GL13.GL_TEXTURE0);
            if (transparent) {
                GL11.glEnable(GL11.GL_BLEND);
                GL14.glBlendColor(1, 1, 1, 0.12F);
                GL11.glBlendFunc(GL11.GL_CONSTANT_ALPHA, GL11.GL_ONE_MINUS_CONSTANT_ALPHA);
                GL11.glDepthMask(false);
            }
            for (int id = 1; id < CONTROLLER; id++) {
                ByteBuffer buffer = buffers[id];
                if (buffer == null || !visible.contains(samples[id])) continue;
                GL11.glInterleavedArrays(GL11.GL_T2F_C4UB_V3F, STRIDE, buffer);
                GL11.glDrawArrays(GL11.GL_QUADS, 0, buffer.remaining() / STRIDE);
            }
        } finally {
            GL11.glPopClientAttrib();
            GL11.glPopAttrib();
            GL11.glPopMatrix();
        }
    }
}
