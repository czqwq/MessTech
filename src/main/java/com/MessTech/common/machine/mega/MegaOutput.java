package com.MessTech.common.machine.mega;

import java.util.Arrays;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.FluidEjectionHelper;
import gregtech.api.util.GTUtility;
import gregtech.api.util.ItemEjectionHelper;

/** Simulate one whole batch with GT's output transactions. No commit here: GT emits the items when work finishes. */
final class MegaOutput {

    private MegaOutput() {}

    static boolean fits(MTEMultiBlockBase machine, ItemStack[] outputs) {
        if (!machine.protectsExcessItem() || outputs.length == 0) return true;
        // VoidProtectionHelper copies a per-recipe stack with copyAmount(), which clamps large harvests to 64.
        return new ItemEjectionHelper(machine.getOutputBusses(), true, true).ejectItems(Arrays.asList(outputs), 1) == 1;
    }

    static boolean fits(MTEMultiBlockBase machine, FluidStack[] outputs) {
        if (!machine.protectsExcessFluid() || outputs.length == 0) return true;
        return new FluidEjectionHelper(machine.getOutputHatches(outputs), true, true)
            .ejectFluids(Arrays.asList(outputs), 1) == 1;
    }

    static int limit(ItemStack[] items, int maxParallel) {
        for (ItemStack item : items) {
            if (item.stackSize > 0) maxParallel = Math.min(maxParallel, Integer.MAX_VALUE / item.stackSize);
        }
        return maxParallel;
    }

    static ItemStack[] scale(ItemStack[] items, int parallel) {
        ItemStack[] result = new ItemStack[items.length];
        for (int i = 0; i < items.length; i++) {
            result[i] = GTUtility.copyAmountUnsafe(Math.multiplyExact(items[i].stackSize, parallel), items[i]);
        }
        return result;
    }
}
