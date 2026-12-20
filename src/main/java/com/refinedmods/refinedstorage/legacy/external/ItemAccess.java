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

import com.google.common.collect.AbstractIterator;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;

/** Snapshot of one inventory's accessible slot indices. Slot contents and permissions are always queried live. */
final class ItemAccess {

    private final IInventory inventory;
    private final int side;
    private final int size;
    private final int[] slots;
    private final BitSet accessible;

    ItemAccess(IInventory inventory, int side) {
        this.inventory = inventory;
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
    }

    private int index(int i) {
        return slots == null ? i : slots[i];
    }

    private boolean allowsExtraction(int slot, ItemStack stack) {
        return accessible == null
            || (accessible.get(slot) && ((ISidedInventory) inventory).canExtractItem(slot, stack, side));
    }

    private boolean visible(int slot, ItemStack stack, List<ItemAccess> preferred) {
        if (!allowsExtraction(slot, stack)) return false;
        for (ItemAccess other : preferred) {
            if (other.allowsExtraction(slot, stack)) return false;
        }
        return true;
    }

    Iterator<RSKey> candidates() {
        return new AbstractIterator<RSKey>() {

            private final Set<RSKey> seen = new HashSet<>();
            private int cursor;

            @Override
            protected RSKey computeNext() {
                while (cursor < size) {
                    int slot = index(cursor++);
                    ItemStack stack = inventory.getStackInSlot(slot);
                    if (stack == null || stack.stackSize <= 0 || !allowsExtraction(slot, stack)) continue;
                    RSKey key = RSKey.of(stack);
                    if (key != null && seen.add(key)) return key;
                }
                return endOfData();
            }
        };
    }

    void scan(Map<RSKey, Long> totals, List<ItemAccess> preferred) {
        for (int i = 0; i < size; i++) {
            int slot = index(i);
            ItemStack stack = inventory.getStackInSlot(slot);
            if (stack == null || stack.stackSize <= 0 || !visible(slot, stack, preferred)) continue;
            RSKey key = RSKey.of(stack);
            if (key != null) totals.merge(key, (long) stack.stackSize, Long::sum);
        }
    }

    long count(RSKey key, boolean fuzzy) {
        long total = 0;
        for (int i = 0; i < size; i++) {
            ItemStack stack = inventory.getStackInSlot(index(i));
            if (stack == null || stack.stackSize <= 0) continue;
            if (key == null) return 1; // Only testing for an empty inventory.
            if (fuzzy ? key.matches(RSKey.of(stack), true) : key.sameItem(stack)) total += stack.stackSize;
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

    /**
     * reserve is used only by the processing pattern preflight. It holds proposed post-insert stacks, so two
     * different ingredients cannot each claim the last empty slot. Never edit stacks returned by getStackInSlot.
     */
    long insert(RSKey key, long amount, boolean execute, List<ItemAccess> preferred, Map<Integer, ItemStack> reserve) {
        return insert(key, amount, execute, preferred, reserve, false);
    }

    long insert(RSKey key, long amount, boolean execute, List<ItemAccess> preferred, Map<Integer, ItemStack> reserve,
        boolean voidExcess) {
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
            for (int i = 0; i < size && extracted < amount; i++) {
                int slot = index(i);
                ItemStack here = inventory.getStackInSlot(slot);
                if (here == null || here.stackSize <= 0 || !key.sameItem(here) || !visible(slot, here, preferred))
                    continue;
                int take = (int) Math.min(amount - extracted, here.stackSize);
                if (!execute) {
                    extracted += take;
                    continue;
                }
                ItemStack result = inventory.decrStackSize(slot, take);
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
