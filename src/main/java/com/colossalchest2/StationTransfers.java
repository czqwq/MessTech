package com.colossalchest2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import com.colossalchest2.storage.Stacks;

import tconstruct.api.ExtendedStackLimitHelper;
import tconstruct.library.modifier.IModifyable;

/** Slot layout of TiC's crafting station. Ordinary workstations never use these operations. */
public final class StationTransfers {

    public static final int PLAYER = 10;
    public static final int SIDE = PLAYER + 36;
    // C0E carries a signed byte each for mode and button. Encode the grid index in the
    // mode and the requested quantity in the button. Never accept an item from the client.
    public static final int FILL = 80;

    private StationTransfers() {}

    public static StationInventory chest(Container window) {
        if (window.inventorySlots.size() > SIDE && window.getSlot(SIDE).inventory instanceof StationInventory chest)
            return chest;
        return null;
    }

    /** Mirror TiC's refillChest + moveToPlayerInventory, including its existing-stack-only chest rule. */
    public static boolean fitsResult(Container window, ItemStack result) {
        if (result == null || result.stackSize <= 0) return true;
        int remaining = result.stackSize;
        boolean modifyable = result.getItem() instanceof IModifyable;
        if (!modifyable) {
            for (int i = SIDE; i < window.inventorySlots.size() && remaining > 0; i++)
                remaining -= refillSpace(window, window.getSlot(i), result);
        }
        for (int i = PLAYER; i < SIDE && remaining > 0; i++) {
            Slot slot = window.getSlot(i);
            if (modifyable) {
                if (!slot.getHasStack() && slot.isItemValid(result) && window.func_94530_a(result, slot))
                    remaining -= ExtendedStackLimitHelper.getStackLimit(slot, result);
            } else if (slot.getHasStack()) {
                remaining -= refillSpace(window, slot, result);
            } else if (slot.isItemValid(result) && window.func_94530_a(result, slot)) {
                remaining -= ExtendedStackLimitHelper.getStackLimit(slot, result);
            }
        }
        return remaining <= 0;
    }

    private static int refillSpace(Container window, Slot slot, ItemStack result) {
        ItemStack stored = slot.getStack();
        if (stored == null || !result.isStackable()
            || !window.func_94530_a(result, slot)
            || stored.getItem() != result.getItem()
            || result.getHasSubtypes() && result.getItemDamage() != stored.getItemDamage()
            || !ItemStack.areItemStackTagsEqual(result, stored)) return 0;
        return Math.max(0, ExtendedStackLimitHelper.getStackLimit(slot, result) - stored.stackSize);
    }

    /** Move directly into a crafting slot without picking up a surplus on the cursor. */
    public static ItemStack fill(Container window, EntityPlayer player, int sourceId, int gridId, int amount) {
        if (sourceId < PLAYER || sourceId >= window.inventorySlots.size()
            || gridId < 1
            || gridId >= PLAYER
            || amount < 1
            || amount > 64) return null;
        Slot source = window.getSlot(sourceId);
        Slot target = window.getSlot(gridId);
        ItemStack stack = source.getStack();
        ItemStack existing = target.getStack();
        if (stack == null || !source.canTakeStack(player)
            || !target.isItemValid(stack)
            || existing != null && !Stacks.same(existing, stack)) return null;
        int previous = existing == null ? 0 : existing.stackSize;
        int space = Math.min(target.getSlotStackLimit(), stack.getMaxStackSize()) - previous;
        int count = Math.min(Math.min(amount, space), stack.stackSize);
        if (count <= 0) return null;
        ItemStack result = stack.copy();
        ItemStack moved = source.decrStackSize(count);
        if (moved == null || moved.stackSize <= 0) return null;
        target.putStack(Stacks.copy(moved, previous + moved.stackSize));
        source.onPickupFromSlot(player, moved);
        return result;
    }
}
