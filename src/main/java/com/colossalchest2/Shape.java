package com.colossalchest2;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.world.World;

import com.colossalchest2.ColossalChests.Part;
import com.colossalchest2.ColossalChests.Tier;

/** A core may be anywhere on a face. Never load chunks while trying candidate cubes. */
public record Shape(int x, int y, int z, int size) {

    static boolean edge(int a, int size) {
        return a == 0 || a == size - 1;
    }

    static boolean shell(int a, int b, int c, int size) {
        return edge(a, size) || edge(b, size) || edge(c, size);
    }

    public boolean outside(int a, int b, int c) {
        return a < x || b < y || c < z || a >= x + size || b >= y + size || c >= z + size;
    }

    static Shape find(CoreTile core) {
        World world = core.getWorldObj();
        Tier tier = core.block().tier;
        // A corner has three neighbours, every other shell position has at least four.
        int adjacent = 0;
        for (net.minecraftforge.common.util.ForgeDirection d : net.minecraftforge.common.util.ForgeDirection.VALID_DIRECTIONS) {
            int i = core.xCoord + d.offsetX, j = core.yCoord + d.offsetY, k = core.zCoord + d.offsetZ;
            if (world.blockExists(i, j, k) && world.getBlock(i, j, k) instanceof ChestBlock) adjacent++;
        }
        if (adjacent < 3) return null;
        for (int n = tier.maxSize; n >= 2; n--) {
            for (int a = 0; a < n; a++) for (int b = 0; b < n; b++) for (int c = 0; c < n; c++) {
                if (!shell(a, b, c, n)) continue;
                int x = core.xCoord - a, y = core.yCoord - b, z = core.zCoord - c;
                if (!world.blockExists(x, y, z) || !(world.getBlock(x, y, z) instanceof ChestBlock)) continue;
                Shape shape = new Shape(x, y, z, n);
                if (shape.valid(core)) return shape;
            }
        }
        return null;
    }

    boolean valid(CoreTile core) {
        World world = core.getWorldObj();
        Tier tier = core.block().tier;
        if (!world.checkChunksExist(x, y, z, x + size - 1, y + size - 1, z + size - 1)) return false;
        for (int a = 0; a < size; a++) for (int b = 0; b < size; b++) for (int c = 0; c < size; c++) {
            int i = x + a, j = y + b, k = z + c;
            if (!shell(a, b, c, size)) {
                if (!world.isAirBlock(i, j, k)) return false;
            } else {
                if (!(world.getBlock(i, j, k) instanceof ChestBlock block) || block.part == Part.MINI
                    || block.tier != null && block.tier != tier) return false;
                if (!(world.getTileEntity(i, j, k) instanceof ChestTile tile)) return false;
                if (block.part == Part.CORE && tile != core) return false;
                if ((tile.bound || core.shape == this) && !tile.belongs(core)) return false;
            }
        }
        return true;
    }

    List<ChestTile> members(World world) {
        List<ChestTile> result = new ArrayList<>();
        for (int a = 0; a < size; a++) for (int b = 0; b < size; b++) for (int c = 0; c < size; c++) {
            if (shell(a, b, c, size) && world.blockExists(x + a, y + b, z + c)
                && world.getTileEntity(x + a, y + b, z + c) instanceof ChestTile tile) result.add(tile);
        }
        return result;
    }
}
