package com.appliedbotania.mixin;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.appliedbotania.pool.InterfacePools;

import appeng.helpers.DualityInterface;
import appeng.helpers.IInterfaceHost;
import appeng.parts.automation.UpgradeInventory;
import appeng.tile.inventory.InvOperation;

@Mixin(value = DualityInterface.class, remap = false)
abstract class InterfaceChanges {

    @Shadow
    @Final
    private IInterfaceHost iHost;
    @Shadow
    @Final
    private UpgradeInventory upgrades;

    @Inject(method = "readFromNBT", at = @At("RETURN"), require = 1)
    private void appliedbotania$load(NBTTagCompound tag, CallbackInfo ci) {
        if (InterfacePools.hasCard(upgrades)) InterfacePools.track(iHost);
    }

    @Inject(method = "onChangeInventory", at = @At("RETURN"), require = 1)
    private void appliedbotania$update(IInventory inventory, int index, InvOperation op, ItemStack oldStack,
        ItemStack newStack, CallbackInfo ci) {
        if (inventory == upgrades) InterfacePools.track(iHost);
    }
}
