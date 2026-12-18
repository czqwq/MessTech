package com.colossalchest2;

import java.util.Arrays;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.colossalchest2.api.upgrade.ChestUpgrade;
import com.colossalchest2.storage.DeepSlot;
import com.colossalchest2.storage.Stacks;

/** Client state for one open chest. A header starts a new snapshot, omitting empty slots. */
final class ChestView {

    final DeepSlot[] slots = new DeepSlot[108];
    final ItemStack[] upgrades = new ItemStack[64];
    final int[] room = new int[slots.length];
    final boolean[] simplified = new boolean[slots.length];
    final boolean[] extractOnly = new boolean[slots.length];
    final long[] capacities = new long[slots.length];
    int sockets;
    int size;

    void update(int id, NBTTagCompound tag) {
        if (id == ChestSync.HEADER) {
            sockets = Math.max(0, Math.min(upgrades.length, tag.getInteger("sockets")));
            size = Math.max(0, Math.min(slots.length, tag.getInteger("size")));
            Arrays.fill(slots, DeepSlot.EMPTY);
            Arrays.fill(room, 0);
            Arrays.fill(simplified, false);
            Arrays.fill(extractOnly, false);
            Arrays.fill(capacities, 0);
            for (int i = 0; i < upgrades.length; i++) upgrades[i] = Stacks.get(tag, "upgrade" + i);
        } else if (id == ChestSync.ROOM) {
            int[] spaces = tag.getIntArray("room");
            if (spaces.length == size) System.arraycopy(spaces, 0, room, 0, size);
        } else if (id >= 0 && id < size) {
            slots[id] = Stacks.readSlot(tag);
            capacities[id] = tag.getLong("capacity");
            simplified[id] = tag.getBoolean("simplified");
            extractOnly[id] = tag.getBoolean("extractOnly");
        }
    }

    boolean has(ChestUpgrade type) {
        for (ItemStack item : upgrades) if (item != null && item.getItem() == type.item) return true;
        return false;
    }
}
