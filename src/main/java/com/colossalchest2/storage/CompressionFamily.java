package com.colossalchest2.storage;

import java.util.List;

import net.minecraft.item.ItemStack;

/** Largest form first. Ratios are measured in the smallest form, including metadata. */
public record CompressionFamily(List<ItemStack> forms, long[] ratios) {

    public boolean equivalent(CompressionFamily other) {
        if (other == this) return true;
        if (other == null || !java.util.Arrays.equals(ratios, other.ratios)) return false;
        for (int i = 0; i < size(); i++) if (!Stacks.same(get(i), other.get(i))) return false;
        return true;
    }

    public int size() {
        return forms.size();
    }

    public ItemStack get(int index) {
        return forms.get(index);
    }

    public long units(int index) {
        return ratios[index];
    }

    public int indexOf(ItemStack type) {
        for (int i = 0; i < size(); i++) if (Stacks.same(type, get(i))) return i;
        return -1;
    }

    public long toBaseUnits(int index, long n) {
        return CapacityProfile.saturatedMultiply(n, units(index));
    }

    public long fromBaseUnits(int index, long n) {
        return n / units(index);
    }

    public long remainderBaseUnits(int index, long n) {
        return n % units(index);
    }
}
