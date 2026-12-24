/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

import li.cil.oc2.robot.RobotEntity;

/** The top and base of the robot hover independently, as in OC2's RobotModel. */
final class RobotRenderer extends Render {

    private static final ResourceLocation TEXTURE = new ResourceLocation("oc2", "textures/entity/robot/robot.png");
    private static final float UNIT = 1 / 16f;
    private final ModelRenderer top;
    private final ModelRenderer base;
    private final ModelRenderer core;

    RobotRenderer() {
        ModelBase model = new ModelBase() {};
        model.textureWidth = model.textureHeight = 64;
        top = new ModelRenderer(model, 1, 1).addBox(-7, 8, -7, 14, 6, 14);
        base = new ModelRenderer(model, 1, 23).addBox(-7, 0, -7, 14, 7, 14);
        core = new ModelRenderer(model, 1, 34).addBox(-6, 7, -6, 12, 1, 12);
        shadowSize = 0.4f;
    }

    @Override
    protected ResourceLocation getEntityTexture(Entity entity) {
        return TEXTURE;
    }

    void renderItem() {
        Minecraft.getMinecraft()
            .getTextureManager()
            .bindTexture(TEXTURE);
        GL11.glColor4f(1, 1, 1, 1);
        top.render(UNIT);
        base.render(UNIT);
        float oldX = OpenGlHelper.lastBrightnessX;
        float oldY = OpenGlHelper.lastBrightnessY;
        try {
            renderCore();
        } finally {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, oldX, oldY);
        }
    }

    // Both renderers save GL_ENABLE_BIT and restore the lightmap around the full-bright core.
    private void renderCore() {
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
        GL11.glDisable(GL11.GL_LIGHTING);
        core.render(UNIT);
    }

    @Override
    public void doRender(Entity entity, double x, double y, double z, float yaw, float partialTicks) {
        RobotEntity robot = (RobotEntity) entity;
        float rotation = robot.prevRotationYaw
            + MathHelper.wrapAngleTo180_float(robot.rotationYaw - robot.prevRotationYaw) * partialTicks;
        float baseY = robot.baseOffset(partialTicks);
        float topY = robot.topOffset(partialTicks);
        float oldX = OpenGlHelper.lastBrightnessX;
        float oldY = OpenGlHelper.lastBrightnessY;
        GL11.glPushMatrix();
        GL11.glPushAttrib(GL11.GL_CURRENT_BIT | GL11.GL_ENABLE_BIT | GL11.GL_TEXTURE_BIT);
        try {
            GL11.glTranslated(x, y, z);
            GL11.glRotatef(-rotation, 0, 1, 0);
            bindEntityTexture(robot);
            // The native reset value (-1) contributes white for all three channels.
            int color = robot.getShellColor();
            GL11.glColor3ub((byte) (color >> 16), (byte) (color >> 8), (byte) color);
            GL11.glPushMatrix();
            try {
                GL11.glTranslatef(0, topY, 0);
                GL11.glRotatef(robot.topRotation(partialTicks), 0, 1, 0);
                top.render(UNIT);
                if (robot.running() && robot.getStatusValue() > 0) {
                    status(robot.getStatusColor(), Math.min(1, robot.getStatusValue()));
                }
            } finally {
                GL11.glPopMatrix();
            }
            GL11.glTranslatef(0, baseY, 0);
            base.render(UNIT);
            GL11.glColor4f(1, 1, 1, 1);
            renderCore();
            if (topY > -2 * UNIT) {
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                float pulse = Glow.pulse(robot.ticksExisted, partialTicks);
                Glow.box(
                    -6.25f * UNIT,
                    7 * UNIT,
                    6.25f * UNIT,
                    8 * UNIT,
                    0.16f + 0.19f * pulse,
                    0.43f + 0.52f * pulse,
                    0.45f + 0.55f * pulse);
            }
        } finally {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, oldX, oldY);
            GL11.glPopAttrib();
            GL11.glPopMatrix();
        }
    }

    private static void status(int rgb, float value) {
        GL11.glPushAttrib(GL11.GL_CURRENT_BIT | GL11.GL_ENABLE_BIT);
        try {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            Tessellator t = Tessellator.instance;
            t.startDrawingQuads();
            t.setBrightness(0xF000F0);
            t.setColorOpaque_I(rgb);
            for (int i = 0; i < 2; i++) {
                float x0 = (i == 0 ? -4 : 2) * UNIT;
                float x1 = x0 + 2 * UNIT;
                float y0 = 10 * UNIT;
                float y1 = y0 + value * UNIT;
                float z = 7.01f * UNIT;
                t.addVertex(x0, y0, z);
                t.addVertex(x1, y0, z);
                t.addVertex(x1, y1, z);
                t.addVertex(x0, y1, z);
            }
            t.draw();
        } finally {
            GL11.glPopAttrib();
        }
    }
}
