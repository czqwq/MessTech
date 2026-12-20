/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import li.cil.oc2.Content;

/** A short-lived transaction over the robot's own fixed-size inventory, never external inventories. */
final class Cargo {

    private final IInventory inventory;
    private final ItemStack[] before;
    private final ItemStack[] after;

    Cargo(IInventory inventory) {
        this.inventory = inventory;
        before = new ItemStack[inventory.getSizeInventory()];
        after = new ItemStack[before.length];
        for (int i = 0; i < before.length; i++) {
            before[i] = RobotModule.copy(inventory.getStackInSlot(i));
            after[i] = RobotModule.copy(before[i]);
        }
    }

    static ItemStack insert(IInventory inventory, ItemStack stack, int firstSlot) {
        Cargo cargo = new Cargo(inventory);
        ItemStack rest = cargo.insertRange(stack, 0, cargo.after.length, firstSlot);
        return cargo.commit() ? rest : stack;
    }

    /** Replace one item (e.g. fill one bucket), preserving any other members of the stack. */
    boolean replaceOne(int index, ItemStack result) {
        ItemStack stack = after[index];
        if (stack == null || result == null || result.stackSize != 1 || result.getItem() == null) return false;
        if (--stack.stackSize == 0) after[index] = null;
        if (insertRange(result, 0, after.length, index) == null) return true;
        stack.stackSize++;
        after[index] = stack;
        return false;
    }

    void set(int index, ItemStack stack) {
        after[index] = RobotModule.copy(stack);
    }

    boolean fits(ItemStack stack, int begin, int end, int firstSlot) {
        ItemStack[] saved = new ItemStack[end - begin];
        for (int i = begin; i < end; i++) saved[i - begin] = RobotModule.copy(after[i]);
        boolean accepted = insertRange(stack, begin, end, firstSlot) == null;
        System.arraycopy(saved, 0, after, begin, saved.length);
        return accepted;
    }

    ItemStack insertRange(ItemStack stack, int begin, int end, int firstSlot) {
        ItemStack rest = RobotModule.copy(stack);
        int size = end - begin;
        for (int i = 0; rest != null && i < size; i++) {
            int index = begin + (Math.max(0, firstSlot - begin) + i) % size;
            ItemStack current = after[index];
            if (current != null
                && (!current.isStackable() || !rest.isStackable() || !RobotModule.same(rest, current))) {
                continue;
            }
            if (!inventory.isItemValidForSlot(index, rest)) continue;
            int amount = Math.min(inventory.getInventoryStackLimit(), rest.getMaxStackSize());
            if (current != null) amount -= current.stackSize;
            if (amount <= 0) continue;
            amount = Math.min(rest.stackSize, amount);
            if (current == null) {
                after[index] = rest.copy();
                after[index].stackSize = amount;
            } else {
                current.stackSize += amount;
            }
            rest.stackSize -= amount;
            if (rest.stackSize == 0) rest = null;
        }
        return rest;
    }

    boolean commit() {
        for (int i = 0; i < before.length; i++) {
            if (!ItemStack.areItemStacksEqual(before[i], inventory.getStackInSlot(i))) return false;
            ItemStack stack = after[i];
            if (stack == null || ItemStack.areItemStacksEqual(before[i], stack)) continue;
            if (stack.getItem() == null || !inventory.isItemValidForSlot(i, stack)
                || stack.stackSize <= 0
                || stack.stackSize > Math.min(stack.getMaxStackSize(), inventory.getInventoryStackLimit())
                || !Content.fitsPacket(stack)) return false;
        }
        for (int i = 0; i < before.length; i++) {
            if (!ItemStack.areItemStacksEqual(before[i], after[i])) inventory.setInventorySlotContents(i, after[i]);
        }
        inventory.markDirty();
        return true;
    }
}
