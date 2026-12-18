package com.colossalchest2.capability;

import net.minecraft.item.ItemStack;

import com.colossalchest2.storage.ChestStorage;
import com.colossalchest2.storage.DeepSlot;
import com.colossalchest2.storage.DisplayStats;

/**
 * Redstone signals derived from a {@link ChestStorage}.
 *
 * @author rubensworks
 */
public class StorageSignals {

    /**
     * Comparator signal following the vanilla container formula, using the deep slot capacities:
     * 0 when empty, otherwise 1 to 15 by the average fill ratio of all slots.
     * Vanilla and loader helpers divide by the item's max stack size, which overshoots for deep slots.
     *
     * @param storage A storage.
     * @return A signal from 0 to 15.
     */
    public static int getComparatorSignal(ChestStorage storage) {
        int slots = storage.getSlotCount();
        if (slots == 0) {
            return 0;
        }
        double fill = 0;
        boolean any = false;
        for (int slot = 0; slot < slots; slot++) {
            DeepSlot deepSlot = storage.getSlot(slot);
            if (deepSlot.getCount() > 0 || deepSlot.getRemainder() > 0) {
                any = true;
                fill += storage.fillRatio(slot);
            }
        }
        if (!any) {
            return 0;
        }
        return (int) Math.floor(fill / slots * 14.0) + 1;
    }

    /**
     * Comparator signal for one item type: 0 when the chest holds none, otherwise 1 to 15 by how full the slots
     * holding it are.
     *
     * @param storage A storage.
     * @param type    An item type.
     * @return A signal from 0 to 15.
     */
    public static int getComparatorSignal(ChestStorage storage, ItemStack type) {
        DisplayStats stats = DisplayStats.of(storage, type);
        if (stats.count() <= 0) return 0;
        if (stats.capacity() <= 0) return 1;
        if (stats.count() >= stats.capacity()) return 15;
        // Even a double can round capacity - 1 up to capacity for very deep slots.
        return Math.min(14, 1 + (int) (14.0 * stats.count() / stats.capacity()));
    }

}
