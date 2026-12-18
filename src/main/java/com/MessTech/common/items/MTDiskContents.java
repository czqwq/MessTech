package com.MessTech.common.items;

import java.lang.ref.WeakReference;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.MessTech.common.ae.AEInventoryChanges;
import com.MessTech.common.ae.AELargeCount;
import com.MessTech.common.ae.IAELargeCount;
import com.MessTech.init.MessTech;

import appeng.api.implementations.tiles.IChestOrDrive;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.ISaveProvider;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;

/** Server-thread index shared by all handlers of a physical disk. Keys carry identity only. */
final class MTDiskContents<S extends IAEStack<S>> {

    private final Map<S, BigInteger> counts = new HashMap<>();
    private final List<NBTTagCompound> unresolved = new ArrayList<>();
    private final Map<IChestOrDrive, WeakReference<ItemStack>> drives = new WeakHashMap<>();
    private final Runnable dirty;
    private BigInteger total = BigInteger.ZERO;

    MTDiskContents(String id, NBTTagList list, Function<NBTTagCompound, S> decode, Runnable dirty) {
        this.dirty = dirty;
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            try {
                S stack = decode.apply(tag);
                if (stack != null) {
                    BigInteger amount = MTDiskSavedData.readCount(tag);
                    if (amount.signum() > 0) {
                        counts.merge(stack.reset(), amount, BigInteger::add);
                        total = total.add(amount);
                        continue;
                    }
                }
            } catch (RuntimeException e) {
                MessTech.LOG.warn("Cannot decode disk " + id + " entry " + i, e);
            }
            // Missing registrations and unreadable counts must survive edits to the other entries.
            unresolved.add(tag);
        }
    }

    NBTTagList encode() {
        NBTTagList list = new NBTTagList();
        counts.forEach((stack, amount) -> {
            NBTTagCompound tag = new NBTTagCompound();
            stack.writeToNBT(tag);
            MTDiskSavedData.writeCount(tag, amount);
            list.appendTag(tag);
        });
        unresolved.forEach(list::appendTag);
        return list;
    }

    long storedTypes() {
        return (long) counts.size() + unresolved.size();
    }

    long storedCount() {
        return AELargeCount.project(total);
    }

    int status() {
        if (storedTypes() == 0) return 1;
        return storedTypes() < Integer.MAX_VALUE ? 2 : 3;
    }

    boolean canAccept(S stack) {
        return status() < 3 || counts.containsKey(stack);
    }

    BigInteger count(S stack) {
        return counts.getOrDefault(stack, BigInteger.ZERO);
    }

    private S available(S type, BigInteger amount) {
        S stack = type.empty();
        if (stack instanceof IAELargeCount exact) exact.messtech$setExactCount(amount);
        else stack.setStackSize(AELargeCount.project(amount));
        return stack;
    }

    S available(S request) {
        BigInteger amount = counts.get(request);
        return amount == null ? null : available(request, amount);
    }

    void collect(IItemList<S> out, Predicate<S> filter) {
        counts.forEach((type, amount) -> {
            S stack = available(type, amount);
            if (filter == null || filter.test(stack)) out.add(stack);
        });
    }

    private void replace(S key, BigInteger amount) {
        BigInteger previous = amount.signum() == 0 ? counts.remove(key) : counts.put(key, amount);
        if (previous != null) total = total.subtract(previous);
        total = total.add(amount);
    }

    /** A single AE operation transfers only the public long quantity, even for an extended request. */
    void change(S stack, long delta, ISaveProvider host) {
        S key = stack.empty();
        BigInteger next = count(key).add(BigInteger.valueOf(delta));
        if (next.signum() < 0) throw new IllegalArgumentException("Disk underflow");
        replace(key, next);
        dirty.run();
        if (drives.isEmpty() || (drives.size() == 1 && drives.containsKey(host))) return;
        notifyGrids(
            host,
            Collections.singletonList(
                key.empty()
                    .setStackSize(delta)));
    }

    /** All validation and creation of notification stacks precedes the first write. */
    void commit(Map<S, BigInteger> finalAmounts) {
        List<S> changes = new ArrayList<>();
        finalAmounts
            .forEach((stack, amount) -> AEInventoryChanges.append(changes, stack, amount.subtract(count(stack))));
        if (changes.isEmpty()) return;
        finalAmounts.forEach(this::replace);
        dirty.run();
        notifyGrids(null, changes);
    }

    void track(ISaveProvider host, ItemStack disk) {
        if (host instanceof IChestOrDrive drive) {
            WeakReference<ItemStack> ref = drives.get(drive);
            if (ref == null || ref.get() != disk) drives.put(drive, new WeakReference<>(disk));
        }
    }

    private static boolean stillMounted(IChestOrDrive drive, ItemStack disk) {
        if (disk == null) return false;
        if (!(drive instanceof IInventory inventory)) return true;
        for (int slot = 0; slot < inventory.getSizeInventory(); slot++) {
            if (inventory.getStackInSlot(slot) == disk) return true;
        }
        return false;
    }

    private static IGrid gridOf(ISaveProvider host) {
        if (!(host instanceof IChestOrDrive drive)) return null;
        IGridNode node = drive.getActionableNode();
        return node == null ? null : node.getGrid();
    }

    /** NetworkMonitor handles its own grid. Direct assembly and IO port transfers must notify every live grid. */
    private void notifyGrids(ISaveProvider host, List<S> changes) {
        if (drives.isEmpty()) return;
        Set<IGrid> targets = new HashSet<>();
        try {
            drives.entrySet()
                .removeIf(
                    entry -> !stillMounted(
                        entry.getKey(),
                        entry.getValue()
                            .get()));
            for (IChestOrDrive drive : drives.keySet()) {
                IGrid grid = gridOf(drive);
                if (grid != null && !grid.isEmpty()) targets.add(grid);
            }
            targets.remove(gridOf(host));
        } catch (RuntimeException e) {
            MessTech.LOG.warn("Could not resolve a disk's ME network after a transfer", e);
        }
        for (IGrid grid : targets) {
            try {
                IStorageGrid storage = grid.getCache(IStorageGrid.class);
                storage.postAlterationOfStoredItems(
                    changes.get(0)
                        .getStackType(),
                    changes,
                    new BaseActionSource());
            } catch (RuntimeException e) {
                // A listener failure must not make a committed transfer look retryable.
                MessTech.LOG.warn("Could not notify an ME network about a disk transfer", e);
            }
        }
    }
}
