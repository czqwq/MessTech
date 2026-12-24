package com.refinedmods.refinedstorage.legacy.grid;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.legacy.RSKey;

/** Client copy kept in the container so opening an NEI recipe overlay does not tear down the subscription. */
final class GridCatalog {

    record Entry(int id, RSKey key, long amount, boolean craftable, boolean inventoryPattern, String actor,
        long time) {}

    final Map<RSKey, Entry> entries = new HashMap<>();
    final Set<RSKey> changed = new LinkedHashSet<>();
    final Map<RSKey, Integer> progress = new LinkedHashMap<>();
    private final Map<Integer, RSKey> keys = new HashMap<>();
    boolean online;
    boolean reset;
    boolean ready;
    int remaining;
    int skipped;
    int open;
    int orderSequence;
    int redstone = -1;
    long energy;
    long capacity;

    void receive(NBTTagCompound packet) {
        if (packet.getBoolean("reset")) {
            progress.clear();
            entries.clear();
            keys.clear();
            changed.clear();
            ready = false;
            reset = true;
            open = 0;
        }
        online = packet.getBoolean("online");
        energy = packet.getLong("energy");
        capacity = packet.getLong("capacity");
        redstone = packet.getInteger("redstone");
        remaining = packet.getInteger("remaining");
        skipped = packet.getInteger("oversized");
        if (packet.hasKey("open")) open = packet.getInteger("open");
        NBTTagList list = packet.getTagList("entries", NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); ++i) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            int id = tag.getInteger("id");
            RSKey key = keys.get(id);
            if (tag.hasKey("key")) {
                key = RSKey.read(tag.getCompoundTag("key"));
                if (key != null) keys.put(id, key);
            }
            if (key == null) continue;
            changed.add(key);
            long count = tag.getLong("n");
            boolean craft = tag.getBoolean("craft");
            if (count <= 0 && !craft) {
                keys.remove(id);
                entries.remove(key);
            } else {
                entries.put(
                    key,
                    new Entry(
                        id,
                        key,
                        count,
                        craft,
                        tag.getBoolean("carried"),
                        tag.getString("who"),
                        tag.getLong("time")));
            }
        }
        ready = online && (packet.getBoolean("ready") || remaining == 0);
    }

    void tasks(NBTTagCompound packet) {
        progress.clear();
        NBTTagList list = packet.getTagList("tasks", NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); ++i) {
            NBTTagCompound row = list.getCompoundTagAt(i);
            Entry entry = byId(row.getInteger("id"));
            if (entry != null) progress.put(entry.key(), row.getInteger("percent"));
        }
    }

    Entry byId(int id) {
        return entries.get(keys.get(id));
    }
}
