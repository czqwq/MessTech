package com.colossalchest2.storage;

import java.util.Arrays;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

public final class Stacks {

    public static final String CONTENTS = "colossalchests2_contents";

    public static boolean same(ItemStack a, ItemStack b) {
        return a == b || a != null && b != null && a.isItemEqual(b) && ItemStack.areItemStackTagsEqual(a, b);
    }

    public static ItemStack one(ItemStack item) {
        return copy(item, 1);
    }

    public static ItemStack copy(ItemStack item, int count) {
        if (item == null || count <= 0) return null;
        ItemStack result = item.copy();
        result.stackSize = count;
        return result;
    }

    public static boolean canStore(ItemStack type) {
        return type != null && !nested(type.getTagCompound(), 0);
    }

    private static boolean nested(NBTTagCompound tag, int depth) {
        if (tag == null) return false;
        if (depth >= 16 || tag.hasKey(CONTENTS)) return true;
        for (Object key : tag.func_150296_c()) {
            Object value = tag.getTag((String) key);
            if (value instanceof NBTTagCompound child && nested(child, depth + 1)) return true;
            if (value instanceof NBTTagList list && list.func_150303_d() == 10) {
                for (int i = 0; i < list.tagCount(); i++) {
                    if (nested(list.getCompoundTagAt(i), depth + 1)) return true;
                }
            }
        }
        return false;
    }

    public static void put(NBTTagCompound tag, String key, ItemStack stack) {
        if (stack != null) tag.setTag(key, stack.writeToNBT(new NBTTagCompound()));
    }

    public static ItemStack get(NBTTagCompound tag, String key) {
        return tag.hasKey(key) ? ItemStack.loadItemStackFromNBT(tag.getCompoundTag(key)) : null;
    }

    public static NBTTagCompound writeSlot(DeepSlot slot) {
        NBTTagCompound tag = new NBTTagCompound();
        put(tag, "type", slot.getPrototype());
        put(
            tag,
            "form",
            slot.getCompressionForm()
                .orElse(null));
        slot.family()
            .ifPresent(family -> {
                NBTTagList forms = new NBTTagList();
                for (int i = 0; i < family.size(); i++) {
                    NBTTagCompound entry = new NBTTagCompound();
                    put(entry, "item", family.get(i));
                    entry.setLong("units", family.units(i));
                    forms.appendTag(entry);
                }
                tag.setTag("family", forms);
            });
        tag.setLong("count", slot.getCount());
        tag.setLong("remainder", slot.getRemainder());
        tag.setBoolean("locked", slot.isLocked());
        tag.setBoolean("void", slot.isVoiding());
        return tag;
    }

    public static DeepSlot readSlot(NBTTagCompound tag) {
        DeepSlot slot = DeepSlot.of(
            get(tag, "type"),
            Math.max(0, tag.getLong("count")),
            Math.max(0, tag.getLong("remainder")),
            tag.getBoolean("locked"),
            tag.getBoolean("void"),
            get(tag, "form"));
        NBTTagList forms = tag.getTagList("family", 10);
        if (slot.isEmpty() || forms.tagCount() < 2 || forms.tagCount() > 10) return slot;
        java.util.List<ItemStack> items = new java.util.ArrayList<>();
        long[] units = new long[forms.tagCount()];
        for (int i = 0; i < units.length; i++) {
            NBTTagCompound entry = forms.getCompoundTagAt(i);
            ItemStack item = get(entry, "item");
            units[i] = entry.getLong("units");
            if (item == null || units[i] < 1 || units[i] > 387420489L) return slot;
            if (i > 0 && units[i - 1] != units[i] * 4 && units[i - 1] != units[i] * 9) return slot;
            items.add(item);
        }
        if (units[units.length - 1] != 1 || !slot.matches(items.get(0))) return slot;
        return slot.withFamily(new CompressionFamily(items, units));
    }

    public static NBTTagCompound save(ChestStorage storage, ItemStack[] upgrades) {
        NBTTagCompound data = new NBTTagCompound();
        for (int i = 0; i < upgrades.length; i++) put(data, "upgrade" + i, upgrades[i]);
        NBTTagList entries = new NBTTagList();
        for (int i = 0; i < storage.getSlotCount(); i++) {
            DeepSlot slot = storage.getSlot(i);
            if (slot.isEmpty()) continue;
            NBTTagCompound tag = writeSlot(slot);
            tag.setInteger("slot", i);
            entries.appendTag(tag);
        }
        if (entries.tagCount() > 0) {
            data.setTag("slots", entries);
            data.setInteger("size", storage.getSlotCount());
        }
        return data;
    }

    public static void load(NBTTagCompound data, ChestStorage storage, ItemStack[] upgrades) {
        for (int i = 0; i < upgrades.length; i++) upgrades[i] = get(data, "upgrade" + i);
        DeepSlot[] slots = new DeepSlot[Math.max(1, Math.min(108, data.getInteger("size")))];
        Arrays.fill(slots, DeepSlot.EMPTY);
        NBTTagList entries = data.getTagList("slots", 10);
        for (int i = 0; i < entries.tagCount(); i++) {
            NBTTagCompound tag = entries.getCompoundTagAt(i);
            int id = tag.getInteger("slot");
            if (id < 0 || id >= slots.length) continue;
            slots[id] = readSlot(tag);
        }
        storage.setSlotCount(slots.length);
        storage.restoreSlots(slots);
    }
}
