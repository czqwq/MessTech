package com.MessTech.common.machine.mega;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.item.ItemStack;

import gregtech.api.util.GTUtility;

/** Only physical CAL jobs use an ordered track. Pattern inventories provide a single self-contained job. */
final class MegaRailInputs extends ArrayList<ItemStack> {

    private static final long serialVersionUID = 1L;
    private final List<ItemStack> order = new ArrayList<>();
    private final Set<GTUtility.ItemId> seenME = new HashSet<>();

    void accept(ItemStack stack, boolean stockingBus) {
        order.add(stack);
        // Keep duplicate positions for the order check, but never multiply one network's available stock.
        if (!stockingBus || seenME.add(GTUtility.ItemId.createNoCopy(stack))) add(stack);
    }

    boolean matches(ItemStack[] required) {
        if (order.size() < required.length) return false;
        for (int i = 0; i < required.length; i++) {
            if (!GTUtility.areStacksEqual(required[i], order.get(i), true)) return false;
        }
        return true;
    }
}
