package com.MessTech.common.machine.Base;

import static gregtech.api.util.ParallelHelper.addFluidsLong;
import static gregtech.api.util.ParallelHelper.addItemsLong;
import static gregtech.api.util.ParallelHelper.calculateIntegralChancedOutputMultiplier;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntUnaryOperator;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.util.FluidEjectionHelper;
import gregtech.api.util.GTDataUtils;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.api.util.ItemEjectionHelper;

/** Project the recipe once, retaining the original slot chances through filtering and QFT conversion. */
final class MTParallelOutputs {

    // Both GT ejection and the pending output arrays must be representable. Allow up to 65,536 full int stacks
    // plus one remainder per output slot, even on a machine that bypasses void protection via ME.
    private static final long MAX_OUTPUT = 65_536L * Integer.MAX_VALUE;
    private static final int CERTAIN = 10_000;

    private final List<Slot<ItemStack>> items = new ArrayList<>();
    private final List<Slot<FluidStack>> fluids = new ArrayList<>();
    private long maxPerParallel;

    MTParallelOutputs(GTRecipe recipe, int itemLimit, int fluidLimit, double chanceMultiplier,
        Function<ItemStack, FluidStack> conversion) {
        this(
            recipe.mOutputs,
            itemLimit,
            recipe::getOutputChance,
            recipe.mFluidOutputs,
            fluidLimit,
            recipe::getFluidOutputChance,
            chanceMultiplier,
            conversion);
    }

    MTParallelOutputs(ItemStack[] itemOutputs, int itemLimit, IntUnaryOperator itemChance, FluidStack[] fluidOutputs,
        int fluidLimit, IntUnaryOperator fluidChance, double chanceMultiplier,
        Function<ItemStack, FluidStack> conversion) {
        if (itemOutputs != null) {
            for (int i = 0; i < Math.min(itemLimit, itemOutputs.length); i++) {
                ItemStack stack = itemOutputs[i];
                if (stack == null || stack.getItem() == null || stack.stackSize <= 0) continue;
                int chance = (int) (itemChance.applyAsInt(i) * chanceMultiplier);
                if (chance <= 0) continue;
                FluidStack converted = conversion == null ? null : conversion.apply(stack);
                if (converted == null || converted.amount <= 0) {
                    add(items, stack, stack.stackSize, chance);
                } else if (fluids.size() < fluidLimit) {
                    add(fluids, converted, (long) converted.amount * stack.stackSize, chance);
                }
            }
        }
        if (fluidOutputs != null) {
            for (int i = 0; i < Math.min(fluidLimit, fluidOutputs.length) && fluids.size() < fluidLimit; i++) {
                FluidStack stack = fluidOutputs[i];
                if (stack == null || stack.amount <= 0) continue;
                int chance = (int) (fluidChance.applyAsInt(i) * chanceMultiplier);
                if (chance > 0) add(fluids, stack, stack.amount, chance);
            }
        }
    }

    private <T> void add(List<Slot<T>> slots, T stack, long amount, int chance) {
        int maxRolls = 1 + (chance - 1) / CERTAIN;
        if (amount > (MAX_OUTPUT - maxPerParallel) / maxRolls) {
            maxPerParallel = MAX_OUTPUT + 1;
            return;
        }
        long maximum = amount * maxRolls;
        maxPerParallel += maximum;
        slots.add(new Slot<>(stack, amount, chance, maximum));
    }

    int limitParallel(int parallel) {
        return maxPerParallel == 0 ? parallel : (int) Math.min(parallel, MAX_OUTPUT / maxPerParallel);
    }

    record Protection(int getMaxParallel, boolean isItemFull, boolean isFluidFull) {}

    Protection protect(IVoidable machine, boolean protectItems, boolean protectFluids, int parallel) {
        // Use the same recipe-check transactions as VoidProtectionHelper but avoid its 64-item copyAmount cap.
        if (protectItems && !items.isEmpty()
            && !machine.canDumpItemToME(GTDataUtils.mapToList(items, slot -> GTUtility.ItemId.create(slot.stack)))) {
            var buses = machine.getOutputBusses();
            if (buses.isEmpty()) return new Protection(0, true, false);
            parallel = new ItemEjectionHelper(buses, true, true).ejectItems(maximumItems(), parallel);
            if (parallel <= 0) return new Protection(0, true, false);
        }
        if (protectFluids && !fluids.isEmpty()
            && !machine.canDumpFluidToME(GTDataUtils.mapToList(fluids, slot -> GTUtility.FluidId.create(slot.stack)))) {
            List<FluidStack> maximum = maximumFluids();
            var hatches = machine.getOutputHatches(maximum.toArray(new FluidStack[0]));
            if (hatches.isEmpty()) return new Protection(0, false, true);
            parallel = new FluidEjectionHelper(hatches, true, true).ejectFluids(maximum, parallel);
            if (parallel <= 0) return new Protection(0, false, true);
        }
        return new Protection(parallel, false, false);
    }

    List<ItemStack> maximumItems() {
        ArrayList<ItemStack> maximum = new ArrayList<>(items.size());
        for (Slot<ItemStack> slot : items) addItemsLong(maximum, slot.stack, slot.maximum);
        return maximum;
    }

    List<FluidStack> maximumFluids() {
        ArrayList<FluidStack> maximum = new ArrayList<>(fluids.size());
        for (Slot<FluidStack> slot : fluids) addFluidsLong(maximum, slot.stack, slot.maximum);
        return maximum;
    }

    ItemStack[] items(int parallel) {
        ArrayList<ItemStack> result = new ArrayList<>(items.size());
        for (Slot<ItemStack> slot : items) addItemsLong(result, slot.stack, slot.roll(parallel));
        return result.toArray(new ItemStack[0]);
    }

    FluidStack[] fluids(int parallel) {
        ArrayList<FluidStack> result = new ArrayList<>(fluids.size());
        for (Slot<FluidStack> slot : fluids) addFluidsLong(result, slot.stack, slot.roll(parallel));
        return result.toArray(new FluidStack[0]);
    }

    private record Slot<T> (T stack, long amount, int chance, long maximum) {

        long roll(int parallel) {
            // GT multiplies the guaranteed part as int. Keep it wide and delegate only the random part.
            long rolls = (long) (chance / CERTAIN) * parallel;
            int fractional = chance % CERTAIN;
            if (fractional != 0) rolls += calculateIntegralChancedOutputMultiplier(fractional, parallel);
            return amount * rolls;
        }
    }
}
