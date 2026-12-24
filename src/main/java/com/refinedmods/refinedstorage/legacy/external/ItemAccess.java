package com.refinedmods.refinedstorage.legacy.external;

import java.util.BitSet;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.ItemStack;

import com.colossalchest2.ColossalChests.Part;
import com.colossalchest2.PortTile;
import com.colossalchest2.storage.ChestStorage;
import com.google.common.collect.AbstractIterator;
import com.refinedmods.refinedstorage.api.resource.ResourceCount;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;

/** Snapshot of one inventory's accessible slot indices. Slot contents and permissions are always queried live. */
final class ItemAccess {

    private static final int BULK = -1;
    private final IInventory inventory;
    private final DigitalChestAccess chest;
    private final ChestStorage deep;
    private final int side;
    private final int size;
    private final int[] slots;
    private final BitSet accessible;

    ItemAccess(IInventory inventory, int side) {
        this(inventory, side, null);
    }

    ItemAccess(IInventory inventory, int side, ChestStorage deep) {
        this(inventory, side, deep, DigitalChestAccess.resolve(inventory, side));
    }

    ItemAccess(IInventory inventory, int side, ChestStorage deep, DigitalChestAccess chest) {
        this.inventory = inventory;
        this.deep = deep;
        this.side = side;
        int count = inventory.getSizeInventory();
        if (inventory instanceof ISidedInventory sided) {
            int[] exposed = sided.getAccessibleSlotsFromSide(side);
            accessible = new BitSet();
            slots = new int[exposed == null ? 0 : exposed.length];
            int n = 0;
            // Some compatibility inventories report sentinel indices or the same slot multiple times.
            if (exposed != null) {
                for (int slot : exposed) {
                    if (slot < 0 || slot >= count || accessible.get(slot)) continue;
                    accessible.set(slot);
                    slots[n++] = slot;
                }
            }
            size = n;
        } else {
            accessible = null;
            slots = null;
            size = Math.max(0, count);
        }
        this.chest = size == 0 ? null : chest;
    }

    private int readableSlots() {
        return size + (chest == null ? 0 : 1);
    }

    private ItemStack stackAt(int slot) {
        return slot == BULK ? chest.stored() : inventory.getStackInSlot(slot);
    }

    private long amountAt(int slot, ItemStack stack) {
        // A Colossal Chests port returns at most one stack per deep slot. The port still selects the
        // allowed compression form, so only expand the count once this concrete stack is visible.
        return deep == null || slot <= 0 ? stack.stackSize : deep.getAvailable(slot - 1, stack);
    }

    private int index(int i) {
        if (i == size) return BULK;
        return slots == null ? i : slots[i];
    }

    private boolean allowsExtraction(int slot, ItemStack stack) {
        if (slot == BULK) {
            if (chest == null) return false;
            slot = DigitalChestAccess.OUTPUT;
        }
        return accessible == null
            || (accessible.get(slot) && ((ISidedInventory) inventory).canExtractItem(slot, stack, side));
    }

    private boolean visible(int slot, ItemStack stack, List<ItemAccess> preferred) {
        if (!allowsExtraction(slot, stack)) return false;
        for (ItemAccess other : preferred) {
            // Two ports on one chest can expose different compression forms of the same deep slot.
            ItemStack candidate = deep == null ? stack : other.stackAt(slot);
            if (candidate != null && candidate.stackSize > 0 && other.allowsExtraction(slot, candidate)) return false;
        }
        return true;
    }

    Iterator<RSKey> candidates() {
        return new AbstractIterator<RSKey>() {

            private final Set<RSKey> seen = new HashSet<>();
            private int cursor;

            @Override
            protected RSKey computeNext() {
                while (cursor < readableSlots()) {
                    int slot = index(cursor++);
                    ItemStack stack = stackAt(slot);
                    if (stack == null || stack.stackSize <= 0 || !allowsExtraction(slot, stack)) continue;
                    RSKey key = RSKey.of(stack);
                    if (key != null && seen.add(key)) return key;
                }
                return endOfData();
            }
        };
    }

    void scan(Map<RSKey, Long> totals, List<ItemAccess> preferred) {
        for (int i = 0; i < readableSlots(); i++) {
            int slot = index(i);
            ItemStack stack = stackAt(slot);
            if (stack == null || stack.stackSize <= 0 || !visible(slot, stack, preferred)) continue;
            RSKey key = RSKey.of(stack);
            long amount = amountAt(slot, stack);
            if (key != null && amount > 0) totals.merge(key, amount, ResourceCount::saturatedSum);
        }
    }

    long count(RSKey key, boolean fuzzy) {
        long total = 0;
        for (int i = 0; i < readableSlots(); i++) {
            int slot = index(i);
            ItemStack stack = stackAt(slot);
            if (stack == null || stack.stackSize <= 0) continue;
            if (key == null) return 1; // Only testing for an empty inventory.
            if (fuzzy ? key.matches(RSKey.of(stack), true) : key.sameItem(stack)) {
                total = ResourceCount.saturatedSum(total, amountAt(slot, stack));
            }
        }
        return total;
    }

    boolean exposed() {
        return size > 0;
    }

    private boolean accepts(int slot, ItemStack offered) {
        if (accessible != null && !accessible.get(slot)) return false;
        return inventory.isItemValidForSlot(slot, offered)
            && (!(inventory instanceof ISidedInventory sided) || sided.canInsertItem(slot, offered, side));
    }

    /** A sided port may validate the whole incoming stack, including its quantity. */
    private int accepted(int slot, RSKey key, int max) {
        if (accepts(slot, key.item(max))) return max;
        if (max == 1 || !accepts(slot, key.item(1))) return 0;
        int lo = 1;
        int hi = max;
        while (lo + 1 < hi) {
            int mid = lo + (hi - lo) / 2;
            if (accepts(slot, key.item(mid))) lo = mid;
            else hi = mid;
        }
        return lo;
    }

    private boolean claimed(int slot, RSKey key, int max, List<ItemAccess> preferred) {
        for (ItemAccess other : preferred) {
            if (other.accepted(slot, key, max) > 0) return true;
        }
        return false;
    }

    private long insertBulk(RSKey key, long amount, boolean execute, List<ItemAccess> preferred,
        Map<Integer, ItemStack> reserve) {
        // A digital chest stores a single resource. Never reserve it for a second ingredient, nor treat its
        // physical input buffer as another independent storage destination during a batch simulation.
        if (reserve != null && reserve.containsKey(BULK)) return 0;
        if (claimed(DigitalChestAccess.INPUT, key, 1, preferred) || !accepts(DigitalChestAccess.INPUT, key.item(1)))
            return 0;
        int max = (int) Math.min(Integer.MAX_VALUE, amount);
        int moved = chest.insert(key, max, execute);
        if (!execute && reserve != null && moved > 0) reserve.put(BULK, key.item(moved));
        return moved;
    }

    private long insertDeep(RSKey key, long amount, boolean execute, List<ItemAccess> preferred,
        Map<Integer, ItemStack> reserve) {
        // Slot zero enforces the port's own filter, input mode, upgrade restrictions and nesting checks.
        ItemStack offered = key.item(1);
        if (claimed(0, key, 1, preferred) || !accepts(0, offered)) return 0;
        boolean voidWall = inventory instanceof PortTile port && port.block().part == Part.VOID;
        if (reserve == null) return deep.insertAutomated(offered, amount, !execute, voidWall);
        // Processing batches may contain several types. Reserve whole deep slots conservatively, including
        // when two ingredients are alternate compression forms. Never void ingredients during preflight.
        long remaining = amount;
        for (int pass = 0; pass < 2 && remaining > 0; pass++) {
            for (int i = 0; i < deep.getSlotCount() && remaining > 0; i++) {
                if (reserve.containsKey(i) || deep.getSlot(i)
                    .isEmpty() != (pass == 1)) continue;
                long fit = deep.insert(i, offered, remaining, true);
                if (fit > 0) {
                    reserve.put(i, offered);
                    remaining -= fit;
                }
            }
        }
        return amount - remaining;
    }

    /**
     * reserve is used only by the processing pattern preflight. It holds proposed post-insert stacks, so two
     * different ingredients cannot each claim the last empty slot. Never edit stacks returned by getStackInSlot.
     */
    long insert(RSKey key, long amount, boolean execute, List<ItemAccess> preferred, Map<Integer, ItemStack> reserve) {
        return insert(key, amount, execute, preferred, reserve, false);
    }

    long insert(RSKey key, long amount, boolean execute, List<ItemAccess> preferred, Map<Integer, ItemStack> reserve,
        boolean voidExcess) {
        if (amount <= 0) return 0;
        if (deep != null) {
            long inserted = insertDeep(key, amount, execute, preferred, reserve);
            return voidExcess && exposed() ? amount : inserted;
        }
        if (chest != null) {
            long inserted = insertBulk(key, amount, execute, preferred, reserve);
            return voidExcess && inserted < Integer.MAX_VALUE ? amount : inserted;
        }
        int limit = Math.min(key.limit(), inventory.getInventoryStackLimit());
        if (limit <= 0) return 0;
        long inserted = 0;
        try {
            for (int pass = 0; pass < 2 && inserted < amount; pass++) {
                for (int i = 0; i < size && inserted < amount; i++) {
                    int slot = index(i);
                    ItemStack here = reserve == null ? null : reserve.get(slot);
                    if (here == null) here = inventory.getStackInSlot(slot);
                    // Fill matching stacks before using empty slots. A zero-sized GT ghost still fixes the type.
                    if ((here == null) != (pass == 1)) continue;
                    if (here != null && (here.stackSize < 0 || !key.sameItem(here))) continue;
                    int before = here == null ? 0 : here.stackSize;
                    int max = (int) Math.min(amount - inserted, limit - before);
                    if (max <= 0 || claimed(slot, key, max, preferred)) continue;
                    int add = accepted(slot, key, max);
                    if (add == 0) continue;
                    if (execute) {
                        // The setter may consume the stack immediately (e.g. a Colossal Chests input port).
                        ItemStack offered = key.item(before + add);
                        inventory.setInventorySlotContents(slot, offered);
                        // Honor vanilla-style in-place clamping. Never infer acceptance from a subsequent read:
                        // a write-only input or a pipe can forward the accepted items immediately.
                        if (offered.stackSize > before) add = Math.min(add, offered.stackSize - before);
                    } else if (reserve != null) {
                        reserve.put(slot, key.item(before + add));
                    }
                    inserted += add;
                }
            }
            if (execute && inserted > 0) inventory.markDirty();
            if (voidExcess && exposed()) return amount;
        } catch (RuntimeException ex) {
            // Preserve earlier writes. An exception is not evidence that the inventory filled up.
            RefinedStorage.LOG.warn("Error inserting into {} after {} items", inventory.getClass(), inserted, ex);
        }
        return inserted;
    }

    long extract(RSNode requester, RSKey key, long amount, boolean execute, List<ItemAccess> preferred) {
        long extracted = 0;
        try {
            for (int i = 0; i < readableSlots() && extracted < amount; i++) {
                int slot = index(i);
                ItemStack here = stackAt(slot);
                if (here == null || here.stackSize <= 0 || !key.sameItem(here) || !visible(slot, here, preferred))
                    continue;
                if (deep != null && slot > 0) {
                    extracted += deep.extract(slot - 1, here, amount - extracted, !execute);
                    continue;
                }
                int take = (int) Math.min(amount - extracted, here.stackSize);
                if (!execute) {
                    extracted += take;
                    continue;
                }
                ItemStack result = slot == BULK ? chest.extract(key, take) : inventory.decrStackSize(slot, take);
                if (result == null || result.stackSize <= 0) continue;
                int moved = key.sameItem(result) ? Math.min(take, result.stackSize) : 0;
                extracted += moved;
                if (result.stackSize > moved) {
                    // A nonconforming inventory returned a different resource or more than requested.
                    ItemStack surplus = result.copy();
                    surplus.stackSize -= moved;
                    requester.drop(surplus);
                    break;
                }
            }
            if (execute && extracted > 0) inventory.markDirty();
        } catch (RuntimeException ex) {
            RefinedStorage.LOG.warn("Error extracting from {} after {} items", inventory.getClass(), extracted, ex);
        }
        return extracted;
    }
}
