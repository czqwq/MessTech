package com.refinedmods.refinedstorage.legacy.grid;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.legacy.RSKey;

/** Client copy kept in the container so opening an NEI recipe overlay does not tear down the subscription. */
final class GridCatalog {

    record Entry(int id, RSKey key, long amount, boolean craftable, String actor, long time) {}

    final Map<RSKey, Entry> entries = new HashMap<>();
    final Set<RSKey> changed = new LinkedHashSet<>();
    private final Map<Integer, RSKey> keys = new HashMap<>();
    boolean online;
    boolean reset;
    boolean ready;
    int remaining;
    int skipped;
    int open;
    int redstone = -1;
    long energy;
    long capacity;

    void receive(NBTTagCompound packet) {
        if (packet.getBoolean("reset")) {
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
                entries.put(key, new Entry(id, key, count, craft, tag.getString("who"), tag.getLong("time")));
            }
        }
        if (online && remaining == 0) ready = true;
    }

    Entry byId(int id) {
        return entries.get(keys.get(id));
    }
}
