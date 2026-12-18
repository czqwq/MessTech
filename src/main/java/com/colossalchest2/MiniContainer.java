package com.colossalchest2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

public class MiniContainer extends Container {

    final MiniTile tile;

    public MiniContainer(EntityPlayer player, MiniTile tile) {
        this.tile = tile;
        for (int i = 0; i < tile.getSizeInventory(); i++) addSlotToContainer(new Slot(tile, i, 44 + i * 18, 20));
        for (int i = 9; i < 36; i++)
            addSlotToContainer(new Slot(player.inventory, i, 8 + ((i - 9) % 9) * 18, 84 + ((i - 9) / 9) * 18));
        for (int i = 0; i < 9; i++) addSlotToContainer(new Slot(player.inventory, i, 8 + i * 18, 142));
        tile.openInventory();
    }

    @Override
    public boolean canInteractWith(EntityPlayer player) {
        return tile.isUseableByPlayer(player);
    }

    @Override
    public void onContainerClosed(EntityPlayer player) {
        super.onContainerClosed(player);
        tile.closeInventory();
    }

    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        Slot slot = getSlot(index);
        if (!slot.getHasStack()) return null;
        ItemStack stack = slot.getStack();
        ItemStack original = stack.copy();
        if (!(index < 5 ? mergeItemStack(stack, 5, inventorySlots.size(), true) : mergeItemStack(stack, 0, 5, false)))
            return null;
        if (stack.stackSize <= 0) slot.putStack(null);
        else slot.onSlotChanged();
        return original;
    }
}
