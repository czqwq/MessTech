package com.colossalchest2;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.UUID;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;

/** Only oversized cores need a world-local payload. Ordinary cores remain self-contained. */
public final class PackedCores extends WorldSavedData {

    private static final String KEY = "colossalchests2_packed";
    static final String REFERENCE = "packedId";
    private NBTTagCompound entries = new NBTTagCompound();

    public PackedCores(String name) {
        super(name);
    }

    private static PackedCores get(World world) {
        PackedCores store = (PackedCores) world.loadItemData(PackedCores.class, KEY);
        if (store == null) {
            store = new PackedCores(KEY);
            world.setItemData(KEY, store);
        }
        return store;
    }

    static boolean fitsPacket(NBTTagCompound data) {
        try {
            // Leave space for the enclosing item tag and for the vanilla NBT size tracker.
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            CompressedStreamTools.write(data, new DataOutputStream(raw));
            return raw.size() < 512 * 1024
                && (raw.size() < 30000 || CompressedStreamTools.compress(data).length < 30000);
        } catch (IOException ignored) {
            return false;
        }
    }

    // Only strip the network copy. Never replace a stored item or its matching key.
    static void simplify(NBTTagCompound tag, String key) {
        if (tag.hasKey(key, 10)) tag.getCompoundTag(key)
            .removeTag("tag");
    }

    static NBTTagCompound pack(World world, NBTTagCompound data) {
        if (data.hasNoTags() || data.hasKey(REFERENCE) || fitsPacket(data)) return data;
        PackedCores store = get(world);
        String id = UUID.randomUUID()
            .toString();
        store.entries.setTag(id, data);
        store.markDirty();
        NBTTagCompound ticket = new NBTTagCompound();
        ticket.setString(REFERENCE, id);
        ticket.setInteger(
            "occupied",
            data.getTagList("slots", 10)
                .tagCount());
        return ticket;
    }

    static boolean available(World world, NBTTagCompound ticket) {
        return !ticket.hasKey(REFERENCE) || get(world).entries.hasKey(ticket.getString(REFERENCE), 10);
    }

    static boolean unpack(World world, NBTTagCompound ticket, CoreTile core) {
        PackedCores store = get(world);
        String id = ticket.getString(REFERENCE);
        if (!store.entries.hasKey(id, 10)) return false;
        com.colossalchest2.storage.Stacks.load(store.entries.getCompoundTag(id), core.storage, core.upgrades);
        store.entries.removeTag(id);
        store.markDirty();
        return true;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        entries = tag.getCompoundTag("entries");
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        tag.setTag("entries", entries);
    }
}
