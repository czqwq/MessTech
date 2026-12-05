package com.MessTech.common.machine.AIC.assembly;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;

/** Exact item/NBT and fluid/NBT accounting. Counts never pass through ItemStack.stackSize. */
public final class AssemblyResources {

    private final Map<IAEStack<?>, Long> amounts = new LinkedHashMap<>();

    public void add(IAEStack<?> stack, long amount) {
        if (stack == null || amount == 0) return;
        IAEStack<?> key = stack.copy()
            .setStackSize(1);
        long next = Math.addExact(amounts.getOrDefault(key, 0L), amount);
        if (next < 0) throw new IllegalArgumentException("Negative resource balance");
        if (next == 0) amounts.remove(key);
        else amounts.put(key, next);
    }

    public long amount(IAEStack<?> stack) {
        return amounts.getOrDefault(stack, 0L);
    }

    public void addAll(AssemblyResources other, long multiplier) {
        for (IAEStack<?> stack : other.stacks()) add(stack, Math.multiplyExact(stack.getStackSize(), multiplier));
    }

    public AssemblyResources copy() {
        AssemblyResources copy = new AssemblyResources();
        copy.addAll(this, 1);
        return copy;
    }

    public List<IAEStack<?>> stacks() {
        List<IAEStack<?>> result = new ArrayList<>(amounts.size());
        amounts.forEach(
            (stack, amount) -> result.add(
                stack.copy()
                    .setStackSize(amount)));
        return result;
    }

    public boolean isEmpty() {
        return amounts.isEmpty();
    }

    public long maximumMultiplier() {
        long limit = Long.MAX_VALUE;
        for (long amount : amounts.values()) limit = Math.min(limit, Long.MAX_VALUE / amount);
        return limit;
    }

    public boolean same(AssemblyResources other) {
        return amounts.equals(other.amounts);
    }

    /** Exact whole-pattern multiplicity, without allocating or serializing a second resource list. */
    public long multiplierOf(AssemblyResources unit) {
        if (unit.isEmpty() || amounts.size() != unit.amounts.size()) return 0;
        long multiplier = 0;
        for (var entry : unit.amounts.entrySet()) {
            long amount = amounts.getOrDefault(entry.getKey(), 0L);
            long each = entry.getValue();
            if (amount <= 0 || amount % each != 0) return 0;
            long factor = amount / each;
            if (multiplier != 0 && multiplier != factor) return 0;
            multiplier = factor;
        }
        return multiplier;
    }

    public IAEStack<?> firstStack() {
        if (amounts.isEmpty()) return null;
        var entry = amounts.entrySet()
            .iterator()
            .next();
        return entry.getKey()
            .copy()
            .setStackSize(entry.getValue());
    }

    public NBTTagList write() {
        NBTTagList list = new NBTTagList();
        for (IAEStack<?> stack : stacks()) {
            NBTTagCompound tag = new NBTTagCompound();
            stack.writeToNBT(tag);
            tag.setBoolean("fluid", stack instanceof IAEFluidStack);
            list.appendTag(tag);
        }
        return list;
    }

    public static AssemblyResources read(NBTTagList list) {
        AssemblyResources result = new AssemblyResources();
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            IAEStack<?> stack = tag.getBoolean("fluid") ? AEFluidStack.loadFluidStackFromNBT(tag)
                : AEItemStack.loadItemStackFromNBT(tag);
            if (stack == null || stack.getStackSize() <= 0)
                throw new IllegalArgumentException("Invalid saved resource");
            result.add(stack, stack.getStackSize());
        }
        return result;
    }

    public String describe() {
        StringBuilder text = new StringBuilder();
        for (IAEStack<?> stack : stacks()) {
            if (text.length() > 0) text.append("\n");
            String name = stack instanceof IAEItemStack item ? item.getItemStack()
                .getDisplayName()
                : ((IAEFluidStack) stack).getFluidStack()
                    .getLocalizedName();
            text.append(String.format("%,d", stack.getStackSize()))
                .append(" × ")
                .append(name);
            if (stack instanceof IAEFluidStack) text.append(" mB");
        }
        return text.toString();
    }
}
