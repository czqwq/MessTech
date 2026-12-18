package com.appliedbotania.mixin;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.appliedbotania.BotaniaApplie;
import com.appliedbotania.pool.InterfacePools;

import appeng.helpers.DualityInterface;
import appeng.parts.automation.UpgradeInventory;
import appeng.tile.inventory.IAEAppEngInventory;

@Mixin(value = UpgradeInventory.class, remap = false)
abstract class InterfaceUpgrades {

    @Shadow
    @Final
    private IAEAppEngInventory parent;

    @Inject(method = "isItemValidForSlot", at = @At("HEAD"), cancellable = true, remap = true, require = 1)
    private void appliedbotania$poolCard(int slot, ItemStack stack, CallbackInfoReturnable<Boolean> result) {
        if (stack != null && stack.getItem() == BotaniaApplie.poolCard && parent instanceof DualityInterface)
            result.setReturnValue(!InterfacePools.hasCard((IInventory) this));
    }
}
