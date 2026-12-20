/* SPDX-License-Identifier: MIT */
package li.cil.oc2.bus;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.block.DeviceTile;

/** OC2's cable bounds in sixteenths of a block, including the individual plug plates. */
public final class BusShape {

    record Shape(AxisAlignedBB bounds, List<AxisAlignedBB> parts) {}

    private static final int CORE = 1 << 12;
    private static final AxisAlignedBB FULL = AxisAlignedBB.getBoundingBox(0, 0, 0, 1, 1, 1);
    private static final Shape COVERED = new Shape(FULL, List.of(FULL));
    private static final Shape[] SHAPES = makeShapes();

    private BusShape() {}

    private static Shape[] makeShapes() {
        AxisAlignedBB core = box(ForgeDirection.UNKNOWN, 5, 0);
        AxisAlignedBB[] arms = new AxisAlignedBB[6];
        AxisAlignedBB[] plates = new AxisAlignedBB[6];
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            arms[side.ordinal()] = box(side, 5, 5);
            plates[side.ordinal()] = box(side, 4, 1);
        }
        Shape[] shapes = new Shape[1 << 13];
        for (int wires = 0; wires < 64; wires++) {
            for (int plugs = 0; plugs < 64; plugs++) {
                if ((wires & plugs) != 0) continue;
                List<AxisAlignedBB> parts = new ArrayList<>();
                for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                    if (((wires | plugs) & side.flag) != 0) parts.add(arms[side.ordinal()]);
                    if ((plugs & side.flag) != 0) parts.add(plates[side.ordinal()]);
                }
                int index = wires | (plugs << 6);
                if (wires == 0 && plugs != 0) shapes[index] = combine(parts);
                parts.add(core);
                shapes[index | CORE] = combine(parts);
            }
        }
        return shapes;
    }

    private static Shape combine(List<AxisAlignedBB> parts) {
        AxisAlignedBB bounds = parts.get(0);
        for (int i = 1; i < parts.size(); i++) bounds = bounds.func_111270_a(parts.get(i));
        return new Shape(bounds, List.copyOf(parts));
    }

    private static AxisAlignedBB box(ForgeDirection side, int inset, int length) {
        return AxisAlignedBB.getBoundingBox(
            min(side.offsetX, inset, length),
            min(side.offsetY, inset, length),
            min(side.offsetZ, inset, length),
            1 - min(-side.offsetX, inset, length),
            1 - min(-side.offsetY, inset, length),
            1 - min(-side.offsetZ, inset, length));
    }

    private static double min(int direction, int inset, int length) {
        return (direction < 0 ? 0 : direction > 0 ? 16 - length : inset) / 16.0;
    }

    private static Shape shape(IBlockAccess world, DeviceTile tile) {
        if (BusCable.hasFacade(tile)) return COVERED;
        return shape(BusCable.hasCable(tile), BusCable.connections(world, tile), BusCable.interfaces(tile));
    }

    static Shape shape(boolean core, int wires, int plugs) {
        if (!core && plugs != 0) return SHAPES[plugs << 6];
        return SHAPES[CORE | (wires & ~plugs) | (plugs << 6)];
    }

    public static AxisAlignedBB bounds(IBlockAccess world, DeviceTile tile) {
        return shape(world, tile).bounds.getOffsetBoundingBox(tile.xCoord, tile.yCoord, tile.zCoord);
    }

    public static void collisions(IBlockAccess world, DeviceTile tile, AxisAlignedBB mask, List<AxisAlignedBB> out) {
        for (AxisAlignedBB part : shape(world, tile).parts) {
            AxisAlignedBB box = part.getOffsetBoundingBox(tile.xCoord, tile.yCoord, tile.zCoord);
            if (mask == null || mask.intersectsWith(box)) out.add(box);
        }
    }

    public static MovingObjectPosition ray(World world, DeviceTile tile, Vec3 start, Vec3 end) {
        Vec3 from = start.addVector(-tile.xCoord, -tile.yCoord, -tile.zCoord);
        Vec3 to = end.addVector(-tile.xCoord, -tile.yCoord, -tile.zCoord);
        MovingObjectPosition closest = null;
        for (AxisAlignedBB part : shape(world, tile).parts) {
            MovingObjectPosition hit = part.calculateIntercept(from, to);
            if (hit != null
                && (closest == null || from.squareDistanceTo(hit.hitVec) < from.squareDistanceTo(closest.hitVec))) {
                closest = hit;
            }
        }
        if (closest == null) return null;
        Vec3 hit = closest.hitVec.addVector(tile.xCoord, tile.yCoord, tile.zCoord);
        return new MovingObjectPosition(tile.xCoord, tile.yCoord, tile.zCoord, closest.sideHit, hit);
    }
}
