/* SPDX-License-Identifier: MIT */

package li.cil.oc2.block;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.common.util.ForgeDirection;

/** Immutable local geometry. Never mutate the shared Block's bounds when another chunk may be rendering. */
final class DeviceShape {

    private final List<AxisAlignedBB> parts = new ArrayList<>();
    private AxisAlignedBB bounds;

    DeviceShape(String kind, ForgeDirection face) {
        switch (kind) {
            case "terminal" -> add(face, 0, 0, 10, 16, 16, 16);
            case "flash_drive" -> add(face, 0, 0, 8, 16, 16, 16);
            case "network_connector" -> add(face, 5, 5, 7, 11, 11, 16);
            case "keyboard" -> {
                add(face, 0, 0, 0, 16, 8, 16);
                add(face, 0, 8, 8, 16, 11, 16);
            }
            case "computer" -> {
                add(face, 0, 0, 1, 16, 16, 16);
                add(face, 0, 0, 0, 16, 6, 1);
                add(face, 0, 15, 0, 16, 16, 1);
                add(face, 0, 6, 0, 1, 15, 1);
                add(face, 15, 6, 0, 16, 15, 1);
            }
            case "projector" -> {
                add(face, 1, 0, 2, 15, 16, 16);
                for (int x : new int[] { 0, 15 }) {
                    add(face, x, 0, 2, x + 1, 2, 16);
                    add(face, x, 6, 2, x + 1, 16, 16);
                    add(face, x, 2, 14, x + 1, 6, 16);
                }
                add(face, 0, 0, 0, 16, 4, 2);
                add(face, 0, 12, 0, 16, 16, 2);
                add(face, 0, 4, 0, 4, 12, 2);
                add(face, 12, 4, 0, 16, 12, 2);
            }
            case "bus_cable" -> add(face, 5, 5, 5, 11, 11, 11);
            default -> add(face, 0, 0, 0, 16, 16, 16);
        }
    }

    private void add(ForgeDirection face, int x, int y, int z, int x1, int y1, int z1) {
        AxisAlignedBB box = switch (face) {
            case SOUTH -> box(16 - x1, y, 16 - z1, 16 - x, y1, 16 - z);
            case WEST -> box(z, y, 16 - x1, z1, y1, 16 - x);
            case EAST -> box(16 - z1, y, x, 16 - z, y1, x1);
            case UP -> box(x, 16 - z1, y, x1, 16 - z, y1);
            case DOWN -> box(x, z, 16 - y1, x1, z1, 16 - y);
            default -> box(x, y, z, x1, y1, z1);
        };
        parts.add(box);
        bounds = bounds == null ? box : bounds.func_111270_a(box);
    }

    private static AxisAlignedBB box(int x, int y, int z, int x1, int y1, int z1) {
        return AxisAlignedBB.getBoundingBox(x / 16d, y / 16d, z / 16d, x1 / 16d, y1 / 16d, z1 / 16d);
    }

    AxisAlignedBB bounds(int x, int y, int z) {
        return bounds.getOffsetBoundingBox(x, y, z);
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
