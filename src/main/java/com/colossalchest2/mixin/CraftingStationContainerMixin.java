package com.colossalchest2.mixin;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.colossalchest2.StationInventory;
import com.colossalchest2.StationTransfers;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import tconstruct.tools.inventory.CraftingStationContainer;

@Mixin(value = CraftingStationContainer.class, remap = false)
public abstract class CraftingStationContainerMixin extends Container {

    @Shadow
    EntityPlayer player;

    @Shadow
    public abstract boolean func_94530_a(ItemStack stack, Slot slot);

    // Result, nine crafting slots, then the player's inventory and hotbar.
    @Unique
    private static final int colossalchests2$first = 1 + 9 + 36;

    @Unique
    private boolean colossalchests2$clicking;

    @WrapMethod(method = "slotClick", remap = true)
    private ItemStack colossalchests2$click(int slot, int button, int mode, EntityPlayer player,
        Operation<ItemStack> original) {
        if (inventorySlots.size() <= colossalchests2$first
            || !(getSlot(colossalchests2$first).inventory instanceof StationInventory chest))
            return original.call(slot, button, mode, player);

        boolean side = slot >= colossalchests2$first && slot < inventorySlots.size();
        if (colossalchests2$clicking) {
            // Vanilla retries Shift-click as long as the source refills. Stop after one visible stack.
            if (mode == 1 && (side || slot == 0 && !StationTransfers.fitsResult(this, getSlot(0).getStack())))
                return null;
            return original.call(slot, button, mode, player);
        }
        if (!chest.isUseableByPlayer(player)) return null;
        if (mode >= StationTransfers.FILL && mode < StationTransfers.FILL + 9) {
            int grid = mode - StationTransfers.FILL + 1;
            chest.beginClick();
            try {
                ItemStack result = StationTransfers.fill(this, player, slot, grid, button);
                if (player instanceof EntityPlayerMP target) chest.sync(this, target);
                return result;
            } finally {
                chest.endClick();
            }
        }
        colossalchests2$clicking = true;
        chest.beginClick();
        try {
            if (slot == 0 && mode == 1) {
                ItemStack result = getSlot(0).getStack();
                if (result != null && !StationTransfers.fitsResult(this, result)) return null;
            }
            boolean broadSync = mode == 1 || mode == 6
                || mode == 5 && Container.func_94532_c(button) == 2
                || side && mode == 2;
            ItemStack[] before = broadSync && player instanceof EntityPlayerMP ? colossalchests2$snapshotSlots() : null;
            ItemStack cursor = broadSync
                && player instanceof EntityPlayerMP
                    ? player.inventory.getItemStack() == null ? null
                        : player.inventory.getItemStack()
                            .copy()
                    : null;
            ItemStack result = original.call(slot, button, mode, player);
            if (player instanceof EntityPlayerMP target) {
                if (broadSync) {
                    boolean full = before != null && !ItemStack.areItemStacksEqual(before[0], getSlot(0).getStack());
                    if (full) target.sendContainerToPlayer(this);
                    else if (before != null) {
                        for (int i = 1; i < before.length; i++) {
                            ItemStack after = getSlot(i).getStack();
                            if (!ItemStack.areItemStacksEqual(before[i], after))
                                target.sendSlotContents(this, i, after);
                        }
                    }
                    if (!ItemStack.areItemStacksEqual(cursor, player.inventory.getItemStack())) target.updateHeldItem();
                } else if (side && (mode == 0 || mode == 4)) {
                    target.sendSlotContents(this, slot, getSlot(slot).getStack());
                    target.updateHeldItem();
                }
                chest.sync(this, target);
            }
            return result;
        } finally {
            chest.endClick();
            colossalchests2$clicking = false;
        }
    }

    @Unique
    private ItemStack[] colossalchests2$snapshotSlots() {
        ItemStack[] result = new ItemStack[inventorySlots.size()];
        for (int i = 0; i < result.length; i++) {
            ItemStack stack = getSlot(i).getStack();
            result[i] = stack == null ? null : stack.copy();
        }
        return result;
    }

    @Inject(method = "updateProgressBar", at = @At("HEAD"), remap = true)
    private void colossalchests2$receiveCount(int id, int value, CallbackInfo ci) {
        if (inventorySlots.size() > StationTransfers.SIDE
            && getSlot(StationTransfers.SIDE).inventory instanceof StationInventory chest) chest.receive(id, value);
    }

    @Inject(method = "detectAndSendChanges", at = @At("RETURN"), remap = true, require = 1)
    private void colossalchests2$syncCounts(CallbackInfo ci) {
        if (player != null && !player.worldObj.isRemote
            && inventorySlots.size() > StationTransfers.SIDE
            && getSlot(StationTransfers.SIDE).inventory instanceof StationInventory chest
            && player instanceof EntityPlayerMP target) chest.sync(this, target);
    }
}
