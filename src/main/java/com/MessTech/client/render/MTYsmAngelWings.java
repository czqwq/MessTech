package com.MessTech.client.render;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;

import net.minecraft.entity.player.EntityPlayer;

import org.lwjgl.opengl.GL11;

import com.MessTech.init.MessTech;

/** Connects the wing renderer to the animated back bone without loading YSMU on clients without it. */
public final class MTYsmAngelWings {

    private static Bones bones;
    private static boolean boneAccessFailed;

    private MTYsmAngelWings() {}

    public static void render(EntityPlayer player, Object model, float width, float height, float partialTick) {
        if (model == null || !MTAngelWingsRenderer.shouldRender(player)) return;
        if (!boneAccessFailed && renderOnBone(player, model, width, height, partialTick)) return;

        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(0, 1.31F, 0.18F);
            MTAngelWingsRenderer.draw(player, partialTick, MTAngelWingsRenderer.EMA_SCALE);
        } finally {
            GL11.glPopMatrix();
        }
    }

    private static boolean renderOnBone(EntityPlayer player, Object model, float width, float height,
        float partialTick) {
        GL11.glPushMatrix();
        try {
            if (bones == null) bones = new Bones(model.getClass());
            GL11.glScalef(width, height, width);
            Object ema = bones.find(model, "guyi");
            Object back = ema != null ? ema : bones.find(model, "ElytraLocator");
            if (back != null) {
                // The locator's parent chain carries the body pose. The EMA root's own scale is a visibility toggle.
                bones.applyPose(bones.parent.get(back));
                GL11.glTranslatef(
                    (float) bones.pivotX.invoke(back) / 16F,
                    (float) bones.pivotY.invoke(back) / 16F,
                    (float) bones.pivotZ.invoke(back) / 16F);
            } else {
                Object body = bones.find(model, "UpperBody");
                if (body == null) body = bones.find(model, "UpBody");
                bones.applyPose(body);
                GL11.glTranslatef(0, 1.31F / height, 0.18F / width);
            }
            MTAngelWingsRenderer.draw(player, partialTick, ema != null ? 1F : MTAngelWingsRenderer.EMA_SCALE);
            return true;
        } catch (ReflectiveOperationException e) {
            boneAccessFailed = true;
            MessTech.LOG.warn("Could not attach Angel Wings to a YSMU bone", e);
            return false;
        } finally {
            GL11.glPopMatrix();
        }
    }

    private static final class Bones {

        private final Method getBone;
        private final Method applyBoneTransform;
        private final Field parent;
        private final Method pivotX;
        private final Method pivotY;
        private final Method pivotZ;

        private Bones(Class<?> modelType) throws ReflectiveOperationException {
            ClassLoader loader = modelType.getClassLoader();
            Class<?> bone = Class.forName("software.bernie.geckolib3.geo.render.built.GeoBone", false, loader);
            Class<?> renderUtils = Class.forName("software.bernie.geckolib3.util.RenderUtils", false, loader);
            getBone = modelType.getMethod("getBone", String.class);
            applyBoneTransform = renderUtils.getMethod("prepMatrixForBone", bone);
            parent = bone.getField("parent");
            pivotX = bone.getMethod("getPivotX");
            pivotY = bone.getMethod("getPivotY");
            pivotZ = bone.getMethod("getPivotZ");
        }

        private Object find(Object model, String name) throws ReflectiveOperationException {
            return ((Optional<?>) getBone.invoke(model, name)).orElse(null);
        }

        private void applyPose(Object bone) throws ReflectiveOperationException {
            if (bone == null) return;
            applyPose(parent.get(bone));
            applyBoneTransform.invoke(null, bone);
        }
    }
}
