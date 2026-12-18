package com.MessTech.common.mixin.late;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import com.MessTech.common.pattern.MachinePatternMetadata;

import appeng.api.networking.energy.IEnergySource;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.parts.IPatternTerminal;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.helpers.PatternEncodingHelper;

@Mixin(value = PatternEncodingHelper.class, remap = false)
public abstract class MixinPatternEncoding_RecipeMap {

    @Redirect(
        method = "encode",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/inventory/IInventory;setInventorySlotContents(ILnet/minecraft/item/ItemStack;)V",
            remap = true))
    private static void messtech$stamp(IInventory inv, int slot, ItemStack stack, IPatternTerminal terminal,
        IEnergySource power, IMEMonitor<IAEItemStack> monitor, BaseActionSource source, String author, World world) {
        if (slot == 1) MachinePatternMetadata.stamp(terminal, stack);
        inv.setInventorySlotContents(slot, stack);
    }
}
