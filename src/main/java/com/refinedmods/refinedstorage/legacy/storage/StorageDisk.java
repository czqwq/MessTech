package com.refinedmods.refinedstorage.legacy.storage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceList;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceListImpl;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.Storage;
import com.refinedmods.refinedstorage.api.storage.StorageImpl;
import com.refinedmods.refinedstorage.api.storage.TransferHelper;
import com.refinedmods.refinedstorage.api.storage.limited.LimitedStorage;
import com.refinedmods.refinedstorage.api.storage.limited.LimitedStorageImpl;
import com.refinedmods.refinedstorage.api.storage.tracked.TrackedResource;
import com.refinedmods.refinedstorage.api.storage.tracked.TrackedStorage;
import com.refinedmods.refinedstorage.legacy.RSKey;

/** A single item or fluid medium. Only an acquired drive slot, portable grid, or disk interface can mutate it. */
final class StorageDisk implements LimitedStorage, TrackedStorage {

    final String id;
    String kind;
    final boolean fluid;
    private final RSStorageData repository;
    private long capacity;
    private final MutableResourceList index = MutableResourceListImpl.orderPreserving();
    private final StorageImpl contents = new StorageImpl(index);
    private final Map<ResourceKey, TrackedResource> lastPlayer = new HashMap<>();
    private final List<NBTTagCompound> unresolved = new ArrayList<>();
    private LimitedStorageImpl available;
    private long reserved;
    private boolean inUse;
    private LinkedHashSet<ResourceKey> exportKeys;

    StorageDisk(RSStorageData repository, String id, String kind) {
        this.repository = repository;
        this.id = id;
        this.kind = kind;
        this.fluid = RSStorage.isFluid(kind);
        this.capacity = RSStorage.capacity(kind);
        this.available = new LimitedStorageImpl(contents, capacity);
    }

    boolean acquire() {
        if (inUse || !repository.claim(this)) return false;
        inUse = true;
        return true;
    }

    boolean inUse() {
        return inUse && repository.current(this);
    }

    void release() {
        inUse = false;
        exportKeys = null;
        repository.released(this);
    }

    /** Expanding an existing medium retains unresolved resources, tracking and UUID without replaying inserts. */
    boolean expand(String newKind) {
        long newCapacity = RSStorage.capacity(newKind);
        if (newCapacity <= capacity || newCapacity == Long.MAX_VALUE
            || fluid != RSStorage.isFluid(newKind)
            || kind.endsWith("_disk") != newKind.endsWith("_disk")
            || kind.endsWith("_block") != newKind.endsWith("_block")
            || !repository.current(this)) return false;
        capacity = newCapacity;
        kind = newKind;
        available = new LimitedStorageImpl(contents, capacity - reserved);
        repository.changed(id);
        return true;
    }

    boolean load(NBTTagCompound tag) {
        if (!(tag.getTag("Resources") instanceof NBTTagList entries)) return false;
        if (entries.tagCount() != 0 && entries.func_150303_d() != NBT.TAG_COMPOUND) return false;
        for (int i = 0; i < entries.tagCount(); ++i) {
            NBTTagCompound entry = entries.getCompoundTagAt(i);
            if (!entry.hasKey("Amount", NBT.TAG_LONG)) return false;
            long amount = entry.getLong("Amount");
            if (amount <= 0 || amount > capacity - getStored()) return false;
            RSKey key = RSKey.read(entry.getCompoundTag("Resource"));
            if (key == null || key.isFluid() != fluid) {
                // A temporarily uninstalled mod must not free space or erase its stacks at the next save.
                unresolved.add(entry);
                reserved += amount;
                continue;
            }
            contents.insert(key, amount, Action.EXECUTE, Actor.EMPTY);
            if (entry.hasKey("By", NBT.TAG_STRING)) {
                // An FML remap may coalesce multiple old registry names into a single resource.
                TrackedResource old = lastPlayer.get(key);
                long time = entry.getLong("At");
                if (old == null || time >= old.getTime()) {
                    lastPlayer.put(key, new TrackedResource(entry.getString("By"), time));
                }
            }
        }
        available = new LimitedStorageImpl(contents, capacity - reserved);
        return true;
    }

    NBTTagCompound save() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("Kind", kind);
        NBTTagList entries = new NBTTagList();
        for (ResourceKey resource : index.getAll()) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setTag("Resource", ((RSKey) resource).write());
            entry.setLong("Amount", index.get(resource));
            TrackedResource player = lastPlayer.get(resource);
            if (player != null) {
                entry.setString("By", player.getSourceName());
                entry.setLong("At", player.getTime());
            }
            entries.appendTag(entry);
        }
        unresolved.forEach(entries::appendTag);
        tag.setTag("Resources", entries);
        return tag;
    }

    @Override
    public long insert(ResourceKey resource, long amount, Action action, Actor actor) {
        if (!inUse() || !(resource instanceof RSKey key) || key.isFluid() != fluid || amount <= 0) return 0;
        long inserted = available.insert(resource, amount, action, actor);
        if (inserted > 0 && action == Action.EXECUTE) {
            exportKeys = null;
            changed(resource, actor);
        }
        return inserted;
    }

    @Override
    public long extract(ResourceKey resource, long amount, Action action, Actor actor) {
        if (!inUse() || !(resource instanceof RSKey key) || key.isFluid() != fluid || amount <= 0) return 0;
        long extracted = available.extract(resource, amount, action, actor);
        if (extracted > 0 && action == Action.EXECUTE) changed(resource, actor);
        return extracted;
    }

    private void changed(ResourceKey resource, Actor actor) {
        repository.changed(id);
        if (!index.contains(resource)) {
            lastPlayer.remove(resource);
        } else if (actor instanceof RSPlayerActor player) {
            lastPlayer.put(resource, new TrackedResource(player.getName(), System.currentTimeMillis()));
        }
    }

    /**
     * An interface owns its disk for the entire drain. Iterate a single ordered snapshot of the keys
     * and look up live amounts, instead of allocating every remaining stack on each one-item transfer.
     * The caller removes depleted keys via this iterator. Inserting or releasing invalidates the snapshot.
     */
    Iterator<ResourceKey> exportKeys() {
        if (exportKeys == null) exportKeys = new LinkedHashSet<>(index.getAll());
        return exportKeys.iterator();
    }

    long amount(ResourceKey key) {
        return index.get(key);
    }

    long exportTo(RSKey key, long quantity, Actor actor, Storage destination) {
        if (!inUse() || key.isFluid() != fluid || quantity <= 0) return 0;
        // Debit and refund against the leased contents. Only commit the net change to player history:
        // a rejected insert of the last stack must not erase the player who stored it.
        long moved = TransferHelper.transfer(key, quantity, actor, available, destination, available);
        if (moved > 0) changed(key, actor);
        return moved;
    }

    @Override
    public Optional<TrackedResource> findTrackedResourceByActorType(ResourceKey resource, Class<? extends Actor> type) {
        return type == RSPlayerActor.class ? Optional.ofNullable(lastPlayer.get(resource)) : Optional.empty();
    }

    @Override
    public Collection<ResourceAmount> getAll() {
        return contents.getAll();
    }

    @Override
    public long getStored() {
        return contents.getStored() + reserved;
    }

    @Override
    public long getCapacity() {
        return capacity;
    }
}
