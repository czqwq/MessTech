package com.MessTech.common.machine.mega;

import java.util.LinkedHashSet;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

/** BartWorks assigns persistent IDs. Never save enum ordinals or a fixed-size slot mask. */
final class MegaImprints {

    private static final String KEY = "mtCircuitImprints";
    private final Set<Integer> ids = new LinkedHashSet<>();

    boolean record(int id, ItemStack stack) {
        if (stack == null || stack.stackSize < 1 || !ids.add(id)) return false;
        stack.stackSize--;
        return true;
    }

    boolean contains(int id) {
        return ids.contains(id);
    }

    int size() {
        return ids.size();
    }

    void save(NBTTagCompound tag) {
        if (ids.isEmpty()) tag.removeTag(KEY);
        else tag.setIntArray(
            KEY,
            ids.stream()
                .mapToInt(Integer::intValue)
                .toArray());
    }

    void load(NBTTagCompound tag) {
        ids.clear();
        if (tag != null) {
            for (int id : tag.getIntArray(KEY)) ids.add(id);
        }
    }
}
