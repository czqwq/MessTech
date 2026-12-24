package com.refinedmods.refinedstorage.legacy.storage;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;

/**
 * Legacy counterpart of StorageRepositoryImpl. WorldServerMulti shares mapStorage with the overworld, so moving a
 * disk between dimensions does not change its identity. Only the server opens storage, on its tick thread.
 */
public final class RSStorageData extends WorldSavedData {

    static final String REFERENCE = "rsStorage";
    static final String USED = "rsStored";
    private static final String NAME = "refinedstorage_storages";
    private static final int VERSION = 1;
    private static final int IDLE_LIMIT = 32;

    private final Map<String, StorageDisk> opened = new HashMap<>();
    private final Set<String> changed = new HashSet<>();
    private final Set<String> idle = new LinkedHashSet<>();
    private NBTTagCompound disks;

    /** MapStorage instantiates this constructor by reflection, even before attempting to read a save. */
    public RSStorageData(String name) {
        super(name);
    }

    static RSStorageData get(World world) {
        if (world == null || world.isRemote || world.mapStorage == null) return null;
        RSStorageData data = (RSStorageData) world.mapStorage.loadData(RSStorageData.class, NAME);
        if (data == null) {
            data = new RSStorageData(NAME);
            data.disks = new NBTTagCompound();
            world.mapStorage.setData(NAME, data);
        }
        // MapStorage catches read failures and may cache an uninitialized WorldSavedData. Never replace such a file.
        return data.disks == null ? null : data;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        opened.clear();
        changed.clear();
        idle.clear();
        disks = null;
        if (tag.getInteger("Version") == VERSION && tag.hasKey("Disks", NBT.TAG_COMPOUND)) {
            disks = tag.getCompoundTag("Disks");
        } else {
            RefinedStorage.LOG.error("Unsupported or damaged Refined Storage save. Storage has been disabled.");
        }
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        if (disks == null) throw new IllegalStateException("Cannot overwrite unread Refined Storage data");
        // The large, unmounted part of the repository stays encoded. Rebuild only mutated disks.
        for (String id : changed) {
            disks.setTag(
                id,
                opened.get(id)
                    .save());
        }
        changed.clear();
        idle.clear();
        opened.values()
            .removeIf(disk -> !disk.inUse());
        tag.setInteger("Version", VERSION);
        tag.setTag("Disks", disks);
    }

    StorageDisk resolve(NBTTagCompound reference, String kind) {
        if (disks == null || reference == null
            || RSStorage.capacity(kind) <= 0
            || (!RSContent.isDisk(kind) && !RSContent.isStorageBlock(kind))) return null;
        if (reference.hasKey(REFERENCE)) return find(reference.getString(REFERENCE), kind);
        // A missing UUID on an otherwise initialized disk is not evidence that the disk is empty.
        if (reference.hasKey(USED)) return null;

        String id = UUID.randomUUID()
            .toString();
        while (disks.hasKey(id) || opened.containsKey(id)) {
            id = UUID.randomUUID()
                .toString();
        }
        StorageDisk disk = new StorageDisk(this, id, kind);
        opened.put(id, disk);
        reference.setString(REFERENCE, id);
        reference.setLong(USED, 0);
        changed(id);
        return disk;
    }

    private StorageDisk find(String id, String kind) {
        StorageDisk existing = opened.get(id);
        if (existing != null) return existing.kind.equals(kind) ? existing : null;
        if (id.isEmpty() || !disks.hasKey(id, NBT.TAG_COMPOUND)) return null;
        NBTTagCompound tag = disks.getCompoundTag(id);
        if (!kind.equals(tag.getString("Kind"))) return null;
        StorageDisk disk = new StorageDisk(this, id, kind);
        if (!disk.load(tag)) return null;
        opened.put(id, disk);
        released(disk);
        return disk;
    }

    boolean current(StorageDisk disk) {
        return opened.get(disk.id) == disk;
    }

    boolean claim(StorageDisk disk) {
        if (!current(disk)) return false;
        idle.remove(disk.id);
        return true;
    }

    // A read-only session may never trigger writeToNBT. Keep recently used media hot for disk interfaces,
    // without retaining a second decoded copy of every unmounted disk the server has seen since startup.
    void released(StorageDisk disk) {
        if (changed.contains(disk.id) || opened.get(disk.id) != disk) return;
        idle.add(disk.id);
        if (idle.size() > IDLE_LIMIT) {
            String oldest = idle.iterator()
                .next();
            idle.remove(oldest);
            opened.remove(oldest);
        }
    }

    void changed(String id) {
        idle.remove(id);
        changed.add(id);
        markDirty();
    }

    boolean removeIfEmpty(NBTTagCompound reference, String kind) {
        if (disks == null || reference == null || !reference.hasKey(REFERENCE)) return false;
        String id = reference.getString(REFERENCE);
        StorageDisk disk = find(id, kind);
        if (disk == null || disk.inUse() || disk.getStored() != 0) return false;
        disks.removeTag(id);
        opened.remove(id);
        changed.remove(id);
        idle.remove(id);
        markDirty();
        return true;
    }
}
