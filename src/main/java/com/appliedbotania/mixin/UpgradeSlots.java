package com.appliedbotania.mixin;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.appliedbotania.item.ItemManaCard;

import appeng.container.slot.SlotRestrictedInput;

@Mixin(value = SlotRestrictedInput.class, remap = false)
abstract class UpgradeSlots {

    @Shadow
    @Final
    private SlotRestrictedInput.PlacableItemType which;

    // At this point the container, backing inventory, slot enablement and edit checks all passed.
    @Inject(
        method = "isItemValid",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/api/AEApi;instance()Lappeng/api/IAppEngApi;",
            ordinal = 0,
            remap = false),
        cancellable = true,
        remap = true,
        require = 1)
    private void appliedbotania$allowCard(ItemStack stack, CallbackInfoReturnable<Boolean> result) {
        if (which == SlotRestrictedInput.PlacableItemType.UPGRADES && stack.getItem() instanceof ItemManaCard)
            result.setReturnValue(true);
    }
}
