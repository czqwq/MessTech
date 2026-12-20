/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Client interpolation and the independently hovering upper and lower parts of the OC2 robot. */
final class RobotAnimation {

    private static final float TOP_IDLE = -2f / 16;
    private static final float BASE_IDLE = -1f / 16;
    private float oldTop = TOP_IDLE;
    private float oldBase = BASE_IDLE;
    private float oldRotation;
    private float top = TOP_IDLE;
    private float base = BASE_IDLE;
    private float rotation;
    private float targetRotation;
    private float rotationSpeed;
    private double targetX;
    private double targetY;
    private double targetZ;
    private float targetYaw;
    private int steps;

    void target(RobotEntity robot, double x, double y, double z, float yaw, int duration) {
        if (robot.getDistanceSq(x, y, z) > 1 || duration <= 0) {
            robot.setPosition(x, y, z);
            robot.rotationYaw = yaw;
            steps = 0;
            return;
        }
        targetX = x;
        targetY = y;
        targetZ = z;
        targetYaw = yaw;
        steps = Math.min(3, duration);
    }

    void tick(RobotEntity robot) {
        if (steps > 0) {
            double dx = (targetX - robot.posX) / steps;
            double dy = (targetY - robot.posY) / steps;
            double dz = (targetZ - robot.posZ) / steps;
            robot.rotationYaw += MathHelper.wrapAngleTo180_float(targetYaw - robot.rotationYaw) / steps;
            steps--;
            movePlatform(robot, dx, dy, dz);
        }
        oldTop = top;
        oldBase = base;
        oldRotation = rotation;
        if (robot.running()) {
            float hover = (float) Math.sin(robot.ticksExisted * 0.03 + robot.getEntityId()) / 32;
            top = approach(top, hover, 0.015f);
            base = approach(base, hover, 0.015f);
            rotation = approach(rotation, targetRotation, rotationSpeed);
            if (rotation == targetRotation) {
                targetRotation = robot.worldObj.rand.nextFloat() * 10 - 5;
                rotationSpeed = 0.165f + robot.worldObj.rand.nextFloat() * 0.015f;
            }
        } else {
            top = approach(top, TOP_IDLE, 0.03f);
            base = approach(base, BASE_IDLE, 0.015f);
            rotation = approach(rotation, 0, 1);
        }
    }

    @SideOnly(Side.CLIENT)
    private static void movePlatform(RobotEntity robot, double dx, double dy, double dz) {
        // The local player sends their own position to the server. Keep their feet on the moving platform.
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        boolean carry = player != null && !player.noClip
            && player.ridingEntity == null
            && !player.capabilities.isFlying
            && Math.abs(player.boundingBox.minY - robot.boundingBox.maxY) < 0.04
            && player.boundingBox.intersectsWith(robot.boundingBox.expand(0, 0.05, 0));
        if (carry && dy > 0) player.moveEntity(0, dy, 0);
        robot.setPosition(robot.posX + dx, robot.posY + dy, robot.posZ + dz);
        if (carry && dy <= 0) player.moveEntity(dx, dy, dz);
    }

    private static float approach(float value, float target, float delta) {
        if (value < target) return Math.min(value + delta, target);
        return Math.max(value - delta, target);
    }

    float topOffset(float partialTick) {
        return oldTop + (top - oldTop) * partialTick;
    }

    float baseOffset(float partialTick) {
        return oldBase + (base - oldBase) * partialTick;
    }

    float topRotation(float partialTick) {
        return oldRotation + (rotation - oldRotation) * partialTick;
    }
}
