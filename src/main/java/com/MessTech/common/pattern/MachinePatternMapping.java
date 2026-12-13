package com.MessTech.common.pattern;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;

import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEStack;

/** Virtual encoded copies keep native AE persistence and all binding NBT without touching stored patterns. */
public final class MachinePatternMapping {

    private MachinePatternMapping() {}

    public static ICraftingPatternDetails details(ItemStack stack, World world) {
        if (stack == null || !(stack.getItem() instanceof ICraftingPatternItem item)) return null;
        return item.getPatternForItem(stack, world);
    }

    public static int limit(ItemStack stack, World world) {
        var details = details(stack, world);
        if (details == null || details.isCraftable() || details.isInputOnly()) return 1;
        long limit = Integer.MAX_VALUE;
        for (var list : new IAEStack<?>[][] { details.getAEInputs(), details.getAEOutputs(),
            details.getCondensedAEInputs(), details.getCondensedAEOutputs() }) {
            for (var entry : list) if (entry != null && entry.getStackSize() > 0)
                limit = Math.min(limit, Long.MAX_VALUE / entry.getStackSize());
        }
        return (int) Math.max(1, limit);
    }

    public static ItemStack mapped(ItemStack raw, int multiplier, World world) {
        if (raw == null) return null;
        ItemStack copy = raw.copy();
        if (multiplier <= 1) return copy;
        var details = details(raw, world);
        if (details == null || details.isCraftable() || details.isInputOnly()) return copy;
        multiplier = Math.min(multiplier, limit(raw, world));
        if (copy.stackTagCompound == null) copy.stackTagCompound = new NBTTagCompound();
        copy.stackTagCompound.setTag("in", multiply(details.getAEInputs(), multiplier));
        copy.stackTagCompound.setTag("out", multiply(details.getAEOutputs(), multiplier));
        return copy;
    }

    private static NBTTagList multiply(IAEStack<?>[] entries, int multiplier) {
        NBTTagList list = new NBTTagList();
        for (var entry : entries) list.appendTag(
            entry == null ? new NBTTagCompound()
                : entry.copy()
                    .setStackSize(Math.multiplyExact(entry.getStackSize(), multiplier))
                    .toNBTGeneric());
        return list;
    }

    /** Native optimization only changes counts. Translate its effective output count back to a slot multiplier. */
    public static int optimizedMultiplier(ItemStack raw, ItemStack optimized, World world) {
        var original = details(raw, world);
        var result = details(optimized, world);
        if (original == null || result == null) return 0;
        var before = original.getCondensedAEOutputs();
        var after = result.getCondensedAEOutputs();
        if (before.length != after.length) return 0;
        for (int i = 0; i < before.length; i++) {
            if (before[i] == null || before[i].getStackSize() <= 0 || after[i] == null) continue;
            if (!before[i].isSameType((Object) after[i])) return 0;
            long base = before[i].getStackSize();
            long amount = after[i].getStackSize();
            if (amount <= 0) return 0;
            if (amount < base) return 1;
            if (amount % base != 0) return 0;
            long requested = amount / base;
            int limit = limit(raw, world);
            while (requested > limit) requested /= 2;
            return (int) Math.max(1, requested);
        }
        return 0;
    }
}
