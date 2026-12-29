package com.MessTech.init;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

/** Retain only the out-of-range data for the lifetime of the loaded chunk. */
public final class MTHeightChunk {

    private static final String[] LISTS = { "Sections", "TileEntities", "TileTicks", "Entities" };
    private final NBTTagCompound hidden = new NBTTagCompound();
    private int[] heights;

    /** A pending Anvil write can still reference the input. Never filter its NBT in place. */
    public NBTTagCompound split(NBTTagCompound root) {
        NBTTagCompound level = root.getCompoundTag("Level");
        NBTTagCompound visible = null;
        for (String key : LISTS) {
            NBTTagList list = level.getTagList(key, 10);
            for (int i = 0; i < list.tagCount(); ++i) {
                if (!outside(key, list.getCompoundTagAt(i))) continue;
                if (visible == null) visible = (NBTTagCompound) root.copy();
                partition(visible.getCompoundTag("Level"), key);
                break;
            }
        }
        int[] map = level.getIntArray("HeightMap");
        for (int i = 0; i < map.length; ++i) {
            if (map[i] >= 0 && map[i] <= 256) continue;
            if (visible == null) visible = (NBTTagCompound) root.copy();
            if (heights == null) heights = map.clone();
            visible.getCompoundTag("Level")
                .getIntArray("HeightMap")[i] = Math.max(0, Math.min(256, map[i]));
        }
        return visible == null ? root : visible;
    }

    private void partition(NBTTagCompound level, String key) {
        NBTTagList source = level.getTagList(key, 10);
        NBTTagList keep = new NBTTagList();
        NBTTagList freeze = new NBTTagList();
        for (int i = 0; i < source.tagCount(); ++i) {
            NBTTagCompound entry = source.getCompoundTagAt(i);
            (outside(key, entry) ? freeze : keep).appendTag(entry);
        }
        hidden.setTag(key, freeze);
        level.setTag(key, keep);
    }

    private static boolean outside(String key, NBTTagCompound entry) {
        if ("Sections".equals(key)) {
            int section = entry.getByte("Y");
            return section < 0 || section >= 16;
        }
        if ("Entities".equals(key)) {
            // Keep the entire riding chain together.
            while (true) {
                NBTTagList pos = entry.getTagList("Pos", 6);
                if (pos.tagCount() >= 2 && outside(pos.func_150309_d(1))) return true;
                if (!entry.hasKey("Riding", 10)) return false;
                entry = entry.getCompoundTag("Riding");
            }
        }
        return outside(entry.getInteger("y"));
    }

    private static boolean outside(double y) {
        return y < 0 || y >= 256;
    }

    public void restoreVisibleHeights(Chunk chunk) {
        if (heights == null) return;
        // Forge can run this on a chunk IO thread. Avoid light updates and neighbouring world reads.
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
        int top = Math.min(255, chunk.getTopFilledSegment() + 15);
        chunk.heightMapMinimum = Integer.MAX_VALUE;
        for (int i = 0; i < 256; ++i) {
            if (heights[i] > 256 || heights[i] < 0) {
                int x = i & 15;
                int z = i >> 4;
                int y = top;
                for (; y >= 0; --y) {
                    ExtendedBlockStorage section = sections[y >> 4];
                    if (section == null) continue;
                    if (chunk.getBlock(x, y, z)
                        .getLightOpacity() != 0) break;
                    if (section.getSkylightArray() != null) section.setExtSkylightValue(x, y & 15, z, 15);
                }
                chunk.heightMap[i] = y + 1;
            }
            chunk.heightMapMinimum = Math.min(chunk.heightMapMinimum, chunk.heightMap[i]);
        }
        chunk.isLightPopulated = false;
    }

    /** Forge supplies a fresh Level on each save. Block arrays and heightMap can still alias the live chunk. */
    public void merge(NBTTagCompound level) {
        for (String key : LISTS) {
            if (!hidden.hasKey(key)) continue;
            NBTTagList current = level.getTagList(key, 10);
            NBTTagList frozen = hidden.getTagList(key, 10);
            for (int i = 0; i < frozen.tagCount(); ++i) current.appendTag(
                frozen.getCompoundTagAt(i)
                    .copy());
            level.setTag(key, current);
        }
        if (heights == null) return;
        int[] map = level.getIntArray("HeightMap")
            .clone();
        for (int i = 0; i < map.length; ++i) {
            if (heights[i] > 256 || heights[i] < 0 && map[i] == 0) map[i] = heights[i];
        }
        level.setIntArray("HeightMap", map);
        level.setBoolean("LightPopulated", false);
    }
}
