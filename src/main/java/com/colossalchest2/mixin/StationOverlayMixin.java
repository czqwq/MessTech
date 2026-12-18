package com.colossalchest2.mixin;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import com.colossalchest2.StationInventory;
import com.colossalchest2.StationTransfers;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import codechicken.nei.FastTransferManager;
import codechicken.nei.recipe.DefaultOverlayHandler;
import codechicken.nei.recipe.DefaultOverlayHandler.DistributedIngred;
import codechicken.nei.recipe.DefaultOverlayHandler.IngredientDistribution;

/** Presents deep-slot quantities to NEI and transfers only the ingredients the grid needs. */
@Mixin(value = DefaultOverlayHandler.class, remap = false)
public abstract class StationOverlayMixin {

    @Unique
    private boolean colossalchests2$withoutDeepSlots;

    @Shadow
    protected abstract List<Slot> getSourceSlots(GuiContainer gui);

    @Shadow
    public abstract DistributedIngred findIngred(List<DistributedIngred> ingredients, ItemStack stack);

    @Shadow
    protected abstract boolean canStack(ItemStack first, ItemStack second);

    @Redirect(
        method = "moveIngredients",
        at = @At(
            value = "INVOKE",
            target = "Lcodechicken/nei/recipe/DefaultOverlayHandler;getSourceSlots(Lnet/minecraft/client/gui/inventory/GuiContainer;)Ljava/util/List;"),
        require = 1)
    private List<Slot> colossalchests2$filterSources(DefaultOverlayHandler handler, GuiContainer gui) {
        List<Slot> sources = getSourceSlots(gui);
        if (!colossalchests2$withoutDeepSlots) return sources;
        List<Slot> filtered = new ArrayList<>();
        for (Slot slot : sources) if (!(slot.inventory instanceof StationInventory)) filtered.add(slot);
        return filtered;
    }

    @org.spongepowered.asm.mixin.injection.Inject(
        method = "findInventoryQuantities",
        at = @org.spongepowered.asm.mixin.injection.At("RETURN"),
        require = 1)
    private void colossalchests2$deepQuantity(GuiContainer gui, List<DistributedIngred> ingredients,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        for (Slot slot : getSourceSlots(gui)) {
            if (!(slot.inventory instanceof StationInventory chest)) continue;
            ItemStack stack = slot.getStack();
            if (stack == null) continue;
            DistributedIngred ingredient = findIngred(ingredients, stack);
            if (ingredient != null)
                ingredient.invAmount += Math.max(0, chest.available(slot.getSlotIndex()) - stack.stackSize);
        }
    }

    @WrapMethod(method = "moveIngredients")
    private void colossalchests2$deepTransfer(GuiContainer gui, List<IngredientDistribution> assigned, int multiplier,
        Operation<Void> original) {
        colossalchests2$withoutDeepSlots = true;
        try {
            original.call(gui, assigned, multiplier);
        } finally {
            colossalchests2$withoutDeepSlots = false;
        }
        for (Slot source : getSourceSlots(gui)) {
            if (!(source.inventory instanceof StationInventory) || !source.getHasStack()
                || !source.canTakeStack(gui.mc.thePlayer)) continue;
            ItemStack stack = source.getStack();
            for (IngredientDistribution distribution : assigned) {
                if (distribution.slots.length == 0 || !source.getHasStack()
                    || !canStack(distribution.permutation, stack)) continue;
                for (Slot destination : distribution.slots) {
                    if (!source.getHasStack()) break;
                    ItemStack existing = destination.getStack();
                    if (existing != null && !canStack(existing, stack)) continue;
                    int before = existing == null ? 0 : existing.stackSize;
                    int desired = Math
                        .min(destination.getSlotStackLimit(), multiplier * distribution.permutation.stackSize);
                    int amount = Math.min(Math.min(64, desired - before), stack.stackSize);
                    if (amount <= 0) continue;
                    FastTransferManager
                        .clickSlot(gui, source.slotNumber, amount, StationTransfers.FILL + destination.slotNumber - 1);
                    distribution.distrib.distributed += amount;
                    stack = source.getStack();
                }
            }
        }
    }
}
