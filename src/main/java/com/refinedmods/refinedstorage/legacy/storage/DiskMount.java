package com.refinedmods.refinedstorage.legacy.storage;

import static com.refinedmods.refinedstorage.legacy.storage.RSStorageData.REFERENCE;

import java.util.Optional;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceListImpl;
import com.refinedmods.refinedstorage.api.storage.AbstractProxyStorage;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.composite.CompositeStorageImpl;
import com.refinedmods.refinedstorage.api.storage.composite.PriorityProvider;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.api.storage.root.RootStorageImpl;
import com.refinedmods.refinedstorage.api.storage.tracked.TrackedResource;
import com.refinedmods.refinedstorage.api.storage.tracked.TrackedStorage;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.network.RSNetwork;

/**
 * RS2 ExposedStorage adapter. A whole drive is a single priority source. Filling the last matching disk in a
 * drive can void excess, but filling the first disk must still allow subsequent slots to receive resources.
 */
final class DiskMount extends CompositeStorageImpl implements PriorityProvider {

    final RSNetwork network;
    final RootStorage root;
    private final RSNode node;
    private final RSStorageData repository;
    private final boolean block;
    private final boolean portable;
    private final boolean diskInterface;
    private final MountedSlot[] slots;
    private MountedSlot transferring;
    private boolean closed;

    DiskMount(RSNode node, RSNetwork network, RSStorageData repository) {
        super(MutableResourceListImpl.create());
        this.node = node;
        this.network = network;
        this.repository = repository;
        this.root = network == null ? new RootStorageImpl() : network.storage();
        this.block = RSContent.isStorageBlock(node.id);
        this.portable = RSContent.isPortable(node.id);
        this.diskInterface = node.is("disk_interface");
        this.slots = new MountedSlot[block ? 1 : node.slots()];
    }

    /** Returns true only for conflicts that can be resolved when another mount releases its disk. */
    boolean load() {
        if (closed || node.isInvalid()) return false;
        boolean waiting = false;
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] != null) continue;
            ItemStack stack = block ? null : node.getStackInSlot(i);
            String kind = block ? node.id : RSContent.id(stack);
            if (!block && (stack == null || stack.stackSize != 1 || !RSContent.isDisk(kind))) continue;
            NBTTagCompound reference = block ? node.data : RSStorage.tag(stack);
            StorageDisk disk = repository.resolve(reference, kind);
            if (disk == null) continue;
            if (!disk.acquire()) {
                waiting = true;
                continue;
            }
            slots[i] = new MountedSlot(i, stack, disk);
            if (!diskInterface) addSource(slots[i]);
            RSStorage.updateHint(node, reference, disk, true);
        }
        return waiting;
    }

    boolean present(int slot) {
        return slot >= 0 && slot < slots.length && slots[slot] != null && slots[slot].current();
    }

    boolean owns(int slot, StorageDisk disk) {
        return present(slot) && slots[slot].disk == disk;
    }

    DiskInterface.Result transfer(int slot) {
        if (!diskInterface || slot >= DiskInterface.INPUTS || transferring != null || !available() || !present(slot)) {
            return DiskInterface.Result.BLOCKED;
        }
        MountedSlot source = slots[slot];
        transferring = source;
        try {
            return DiskInterface.transfer(node, source.disk, root, () -> available() && source.current());
        } finally {
            // External storage callbacks can disconnect this interface in the middle of a transfer.
            // Keep its lease through TransferHelper's rollback, even if the network was detached.
            transferring = null;
            if (closed) source.disk.release();
            else if (source.current()) source.refresh();
        }
    }

    void close() {
        if (closed) return;
        closed = true;
        // The parent must still see the complete getAll() snapshot while subtracting this source from its cache.
        if (!diskInterface && root.hasSource(source -> source == this)) root.removeSource(this);
        for (MountedSlot slot : slots) {
            if (slot != null && slot != transferring) slot.disk.release();
        }
    }

    @Override
    public int getInsertPriority() {
        return node.priority;
    }

    @Override
    public int getExtractPriority() {
        return node.config.hasKey("extractPriority") ? node.config.getInteger("extractPriority") : node.priority;
    }

    private boolean available() {
        return !closed && !node.isInvalid() && (network == null || (node.network == network && node.online()));
    }

    @Override
    public Amount compositeInsert(ResourceKey resource, long amount, Action action, Actor actor) {
        if (!available() || !(resource instanceof RSKey key)) return Amount.ZERO;
        if (!portable && (node.config.getInteger("access") == 2 || !node.matches(key))) return Amount.ZERO;
        long stored = super.insert(resource, amount, action, actor);
        // Report the accepted quantity separately from the actual cache increment (CompositeAwareChild.Amount).
        long accepted = stored < amount && canVoid(key) ? amount : stored;
        return new Amount(accepted, stored);
    }

    private boolean canVoid(RSKey key) {
        if (portable || !node.config.getBoolean("void") || node.config.getBoolean("blacklist")) return false;
        for (RSKey filter : node.filters) {
            if (filter != null && filter.matches(key, node.config.getBoolean("fuzzy"))) {
                for (MountedSlot slot : slots) {
                    if (slot != null && slot.disk.fluid == key.isFluid() && slot.current()) return true;
                }
                break;
            }
        }
        return false;
    }

    @Override
    public Amount compositeExtract(ResourceKey resource, long amount, Action action, Actor actor) {
        // As in RS2, filters constrain inserts. Changing a filter must not strand existing contents.
        if (!available() || (!portable && node.config.getInteger("access") == 1)) return Amount.ZERO;
        long extracted = super.extract(resource, amount, action, actor);
        return new Amount(extracted, extracted);
    }

    /** A slot may be replaced by a hopper or a player before the network's end-of-tick rebuild. */
    private final class MountedSlot extends AbstractProxyStorage implements TrackedStorage {

        private final int slot;
        private final ItemStack stack;
        private final StorageDisk disk;

        private MountedSlot(int slot, ItemStack stack, StorageDisk disk) {
            super(disk);
            this.slot = slot;
            this.stack = stack;
            this.disk = disk;
        }

        private boolean current() {
            if (closed || !disk.inUse()) return false;
            if (block) return disk.kind.equals(node.id) && disk.id.equals(node.data.getString(REFERENCE));
            return node.getStackInSlot(slot) == stack && stack.stackSize == 1
                && disk.kind.equals(RSContent.id(stack))
                && stack.hasTagCompound()
                && disk.id.equals(
                    stack.getTagCompound()
                        .getString(REFERENCE));
        }

        private void refresh() {
            RSStorage.updateHint(node, block ? node.data : stack.getTagCompound(), disk, false);
        }

        @Override
        public long insert(ResourceKey resource, long amount, Action action, Actor actor) {
            if (!current()) return 0;
            long inserted = super.insert(resource, amount, action, actor);
            if (inserted > 0 && action == Action.EXECUTE) refresh();
            return inserted;
        }

        @Override
        public long extract(ResourceKey resource, long amount, Action action, Actor actor) {
            if (!current()) return 0;
            long extracted = super.extract(resource, amount, action, actor);
            if (extracted > 0 && action == Action.EXECUTE) refresh();
            return extracted;
        }

        @Override
        public Optional<TrackedResource> findTrackedResourceByActorType(ResourceKey resource,
            Class<? extends Actor> type) {
            return disk.findTrackedResourceByActorType(resource, type);
        }
    }
}
