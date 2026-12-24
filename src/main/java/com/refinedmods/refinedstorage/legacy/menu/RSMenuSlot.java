package com.refinedmods.refinedstorage.legacy.menu;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

/** Real crafting/pattern grid and portable disk slots. Ghost resources have no vanilla slot. */
public class RSMenuSlot extends Slot {

    protected final RSContext context;

    public RSMenuSlot(RSContext context, int index, int x, int y) {
        super(context.node, index, x, y);
        this.context = context;
    }

    @Override
    public int getSlotStackLimit() {
        return context.node.slotLimit(getSlotIndex());
    }

    @Override
    public boolean isItemValid(ItemStack stack) {
        return stack != null && context.allows(Permission.INSERT)
            && context.node.isItemValidForSlot(getSlotIndex(), stack)
            && (!context.portable || RSMenu.canStoreDisk(context, stack));
    }

    @Override
    public boolean canTakeStack(EntityPlayer player) {
        return player == context.player && (!getHasStack() || context.allows(Permission.EXTRACT));
    }

    @Override
    public void onSlotChanged() {
        super.onSlotChanged();
        if (context.portable) context.changed();
    }
}
