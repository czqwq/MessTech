package com.MessTech.common.mixin.late;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.MessTech.common.machine.hatch.MTPatternIntegrationCore;

import appeng.tile.inventory.AppEngInternalInventory;

@Mixin(targets = "appeng.client.gui.implementations.GuiInterfaceTerminal$InterfaceTerminalEntry", remap = false)
public abstract class MixinInterfaceTerminalEntry_PatternCore {

    @Shadow
    String rawName;
    @Shadow
    int rows;
    @Shadow
    int rowSize;
    @Shadow
    int numSlots;
    @Shadow
    int guiHeight;
    @Shadow
    AppEngInternalInventory inv;
    @Shadow
    private Boolean[] brokenRecipes;
    @Shadow
    Boolean[] useSubstitute;
    @Shadow
    boolean[] filteredRecipes;

    @Inject(method = "setItemInSlot", at = @At("HEAD"), cancellable = true)
    private void messtech$updateSlot(ItemStack stack, int slot, CallbackInfo ci) {
        if (!MTPatternIntegrationCore.NAME_KEY.equals(rawName)) return;
        // A stale partial update can refer to a row that has already been removed.
        if (slot < 0 || slot >= inv.getSizeInventory()) {
            ci.cancel();
            return;
        }
        useSubstitute[slot] = null;
    }

    // AE allocates a rectangle on open, but setItems expects exactly one tag per inventory slot.
    @Inject(method = "<init>", at = @At("RETURN"))
    private void messtech$partialLastRow(CallbackInfo ci) {
        if (!MTPatternIntegrationCore.NAME_KEY.equals(rawName) || inv.getSizeInventory() == numSlots) return;
        inv = new AppEngInternalInventory(null, numSlots, 1);
        brokenRecipes = new Boolean[numSlots];
        useSubstitute = new Boolean[numSlots];
        filteredRecipes = new boolean[numSlots];
    }

    // AE rebuilds inv and brokenRecipes only. Search and substitute filters also index the resized inventory.
    @Inject(method = "fullItemUpdate", at = @At("HEAD"))
    private void messtech$resizeCore(NBTTagList items, int newSize, CallbackInfo ci) {
        if (!MTPatternIntegrationCore.NAME_KEY.equals(rawName)) return;
        useSubstitute = new Boolean[newSize];
        filteredRecipes = new boolean[newSize];
    }

    @Inject(method = "fullItemUpdate", at = @At("RETURN"))
    private void messtech$resizeHeight(NBTTagList items, int newSize, CallbackInfo ci) {
        if (!MTPatternIntegrationCore.NAME_KEY.equals(rawName)) return;
        rows = (newSize + rowSize - 1) / rowSize;
        guiHeight = 18 * rows + 1;
    }
}
