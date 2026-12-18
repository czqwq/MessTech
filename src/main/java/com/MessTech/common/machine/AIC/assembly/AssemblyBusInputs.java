package com.MessTech.common.machine.AIC.assembly;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import appeng.api.storage.data.IAEStack;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;

/** A single input group. CRIB pattern buffers must never be combined with each other. */
public final class AssemblyBusInputs {

    private record Entry(IAEStack<?> identity, ItemStack item, FluidStack fluid, int originalAmount) {

        int amount() {
            return item != null ? item.stackSize : fluid.amount;
        }

        void take(int amount) {
            if (item != null) item.stackSize -= amount;
            else fluid.amount -= amount;
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    public AssemblyBusInputs(Iterable<ItemStack> items, Iterable<FluidStack> fluids) {
        var seen = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        for (ItemStack item : items) if (item != null && item.stackSize > 0 && seen.add(item)) entries.add(
            new Entry(
                AEItemStack.create(item)
                    .setStackSize(1),
                item,
                null,
                item.stackSize));
        for (FluidStack fluid : fluids) if (fluid != null && fluid.amount > 0 && seen.add(fluid)) entries.add(
            new Entry(
                AEFluidStack.create(fluid)
                    .setStackSize(1),
                null,
                fluid,
                fluid.amount));
    }

    public AssemblyResources snapshot() {
        AssemblyResources resources = new AssemblyResources();
        for (Entry entry : entries) resources.add(entry.identity, entry.amount());
        return resources;
    }

    public long parallels(AssemblyResources inputs, long limit) {
        for (IAEStack<?> input : inputs.stacks()) {
            long available = 0;
            for (Entry entry : entries)
                if (entry.identity.equals(input)) available += Math.min(Long.MAX_VALUE - available, entry.amount());
            limit = Math.min(limit, available / input.getStackSize());
        }
        return limit;
    }

    public void restoreLocalInputs() {
        for (Entry entry : entries) {
            if (entry.item != null) entry.item.stackSize = entry.originalAmount;
            else entry.fluid.amount = entry.originalAmount;
        }
    }

    /** Call only after a complete match and successful payment on the same server tick. */
    public void consume(AssemblyResources inputs, long count) {
        if (parallels(inputs, count) < count) throw new IllegalStateException("Input group changed");
        for (IAEStack<?> input : inputs.stacks()) {
            long remaining = Math.multiplyExact(input.getStackSize(), count);
            for (Entry entry : entries) {
                if (!entry.identity.equals(input)) continue;
                int take = (int) Math.min(remaining, entry.amount());
                entry.take(take);
                remaining -= take;
                if (remaining == 0) break;
            }
        }
    }
}
