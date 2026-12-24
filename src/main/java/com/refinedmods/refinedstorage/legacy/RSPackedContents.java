package com.refinedmods.refinedstorage.legacy;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.RegistryNamespaced;
import net.minecraftforge.common.util.Constants.NBT;

/**
 * Wrenches retain installed media, patterns, links and upgrades. A portable grid already carries its
 * own disk. Ordinary input/output buffers, the manual crafting matrix and access cards drop separately.
 */
final class RSPackedContents {

    private static final String CONTENTS = "Contents";

    private RSPackedContents() {}

    static int firstSlot(String id) {
        return switch (id) {
            case "disk_drive", "disk_interface", "autocrafter", "pattern_grid", "network_transmitter" -> 0;
            default -> RSSlots.normal(id);
        };
    }

    /** Return the exclusive upper bound for loose drops. A failed pack never suppresses a single loose item. */
    static int pack(RSNode node, ItemStack drop) {
        return pack(node, drop, Item.itemRegistry);
    }

    static int pack(RSNode node, ItemStack drop, RegistryNamespaced items) {
        int size = node.getSizeInventory();
        int first = firstSlot(node.id);
        if (first >= size) return size;
        NBTTagList contents = new NBTTagList();
        for (int i = first; i < size; i++) {
            ItemStack item = node.getStackInSlot(i);
            if (item == null || item.stackSize <= 0) continue;
            RSKey key = RSKey.of(item, items);
            if (key == null || item.stackSize > node.slotLimit(i) || item.stackSize > item.getMaxStackSize())
                return size;
            NBTTagCompound entry = new NBTTagCompound();
            entry.setByte("Slot", (byte) i);
            entry.setTag("Key", key.write());
            entry.setInteger("Size", item.stackSize);
            contents.appendTag(entry);
        }
        if (contents.tagCount() == 0) return size;
        NBTTagCompound tag = drop.hasTagCompound() ? (NBTTagCompound) drop.getTagCompound()
            .copy() : new NBTTagCompound();
        tag.setTag(CONTENTS, contents);
        if (!RSNodeData.fitsItemPacket(tag) || decode(node.id, tag, items) == null) return size;
        drop.setTagCompound(tag);
        return first;
    }

    static boolean present(ItemStack stack) {
        return stack != null && stack.hasTagCompound()
            && stack.getTagCompound()
                .hasKey(CONTENTS);
    }

    /** Check every entry before vanilla consumes the block item, including registry names from old worlds. */
    static ItemStack[] decode(String id, NBTTagCompound tag) {
        return decode(id, tag, Item.itemRegistry);
    }

    static ItemStack[] decode(String id, NBTTagCompound tag, RegistryNamespaced items) {
        if (!tag.hasKey(CONTENTS, NBT.TAG_LIST)) return null;
        NBTTagList list = tag.getTagList(CONTENTS, NBT.TAG_COMPOUND);
        int first = firstSlot(id);
        int size = RSSlots.normal(id) + RSSlots.upgrades(id);
        if (list.tagCount() == 0 || list.tagCount() > size - first) return null;
        ItemStack[] slots = new ItemStack[size];
        for (int i = 0; i < list.tagCount(); ++i) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            int slot = entry.getByte("Slot");
            int count = entry.getInteger("Size");
            if (!entry.hasKey("Slot", NBT.TAG_BYTE) || slot < first
                || slot >= size
                || slots[slot] != null
                || count <= 0
                || count > RSSlots.limit(id, slot)) return null;
            RSKey key = RSKey.read(entry.getCompoundTag("Key"), items);
            if (key == null || key.isFluid()) return null;
            ItemStack item = key.item(count);
            if (item == null || count > item.getMaxStackSize()) return null;
            String type = RSContent.id(item);
            if (slot >= RSSlots.normal(id)) {
                if (RSSlots.upgradeLimit(id, type) == 0) return null;
            } else if (id.equals("disk_drive") || id.equals("disk_interface")) {
                if (!RSContent.isDisk(type)) return null;
            } else if (!type.equals(id.equals("network_transmitter") ? "network_card" : "pattern")) return null;
            slots[slot] = item;
        }
        return slots;
    }

    static void restore(RSNode node, ItemStack stack) {
        if (!present(stack)) return;
        ItemStack[] slots = decode(node.id, stack.getTagCompound());
        if (slots == null) return;
        for (int i = 0; i < slots.length; ++i) {
            if (slots[i] != null) node.setInventorySlotContents(i, slots[i]);
        }
    }
}
