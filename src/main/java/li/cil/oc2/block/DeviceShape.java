/* SPDX-License-Identifier: MIT */

package li.cil.oc2.block;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

/** Immutable local geometry. Never mutate the shared Block's bounds when another chunk may be rendering. */
final class DeviceShape {

    private final List<AxisAlignedBB> parts = new ArrayList<>();
    private final ForgeDirection right;
    private final ForgeDirection up;
    private final ForgeDirection back;
    private AxisAlignedBB bounds;

    DeviceShape(String kind, int metadata) {
        right = DeviceOrientation.right(kind, metadata);
        up = DeviceOrientation.up(kind, metadata);
        back = DeviceOrientation.facing(kind, metadata)
            .getOpposite();
        switch (kind) {
            case "terminal" -> add(0, 0, 10, 16, 16, 16);
            case "flash_drive" -> add(0, 0, 8, 16, 16, 16);
            case "network_connector" -> add(5, 5, 7, 11, 11, 16);
            case "keyboard" -> {
                add(0, 0, 0, 16, 8, 16);
                add(0, 8, 8, 16, 11, 16);
            }
            case "computer" -> {
                add(0, 0, 1, 16, 16, 16);
                add(0, 0, 0, 16, 6, 1);
                add(0, 15, 0, 16, 16, 1);
                add(0, 6, 0, 1, 15, 1);
                add(15, 6, 0, 16, 15, 1);
            }
            case "projector" -> {
                add(1, 0, 2, 15, 16, 16);
                for (int x : new int[] { 0, 15 }) {
                    add(x, 0, 2, x + 1, 2, 16);
                    add(x, 6, 2, x + 1, 16, 16);
                    add(x, 2, 14, x + 1, 6, 16);
                }
                add(0, 0, 0, 16, 4, 2);
                add(0, 12, 0, 16, 16, 2);
                add(0, 4, 0, 4, 12, 2);
                add(12, 4, 0, 16, 12, 2);
            }
            case "bus_cable" -> add(5, 5, 5, 11, 11, 11);
            default -> add(0, 0, 0, 16, 16, 16);
        }
    }

    private void add(int x, int y, int z, int x1, int y1, int z1) {
        // All orientations are signed axis permutations about the block center.
        int ax = transform(x, y, z, right.offsetX, up.offsetX, back.offsetX);
        int ay = transform(x, y, z, right.offsetY, up.offsetY, back.offsetY);
        int az = transform(x, y, z, right.offsetZ, up.offsetZ, back.offsetZ);
        int bx = transform(x1, y1, z1, right.offsetX, up.offsetX, back.offsetX);
        int by = transform(x1, y1, z1, right.offsetY, up.offsetY, back.offsetY);
        int bz = transform(x1, y1, z1, right.offsetZ, up.offsetZ, back.offsetZ);
        AxisAlignedBB box = AxisAlignedBB.getBoundingBox(
            Math.min(ax, bx) / 16d,
            Math.min(ay, by) / 16d,
            Math.min(az, bz) / 16d,
            Math.max(ax, bx) / 16d,
            Math.max(ay, by) / 16d,
            Math.max(az, bz) / 16d);
        parts.add(box);
        bounds = bounds == null ? box : bounds.func_111270_a(box);
    }

    private static int transform(int x, int y, int z, int right, int up, int back) {
        return 8 + (x - 8) * right + (y - 8) * up + (z - 8) * back;
    }

    AxisAlignedBB bounds(int x, int y, int z) {
        return bounds.getOffsetBoundingBox(x, y, z);
    }

    boolean canFit(World world, int x, int y, int z, Entity placer) {
        for (AxisAlignedBB part : parts) {
            if (!world.checkNoEntityCollision(part.getOffsetBoundingBox(x, y, z), placer)) return false;
        }
        return true;
    }

    void collisions(int x, int y, int z, AxisAlignedBB mask, List<AxisAlignedBB> list) {
        for (AxisAlignedBB part : parts) {
            AxisAlignedBB box = part.getOffsetBoundingBox(x, y, z);
            if (mask == null || mask.intersectsWith(box)) list.add(box);
        }
    }

    MovingObjectPosition ray(int x, int y, int z, Vec3 start, Vec3 end) {
        Vec3 from = start.addVector(-x, -y, -z);
        Vec3 to = end.addVector(-x, -y, -z);
        MovingObjectPosition hit = null;
        for (AxisAlignedBB part : parts) {
            MovingObjectPosition next = part.calculateIntercept(from, to);
            if (next != null
                && (hit == null || from.squareDistanceTo(next.hitVec) < from.squareDistanceTo(hit.hitVec))) {
                hit = next;
            }
        }
        return hit == null ? null : new MovingObjectPosition(x, y, z, hit.sideHit, hit.hitVec.addVector(x, y, z));
    }
}
