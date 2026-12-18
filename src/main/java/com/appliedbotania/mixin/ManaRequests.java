package com.appliedbotania.mixin;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.appliedbotania.ae2.WirelessManaRequests;

import vazkii.botania.api.mana.ManaItemHandler;

@Mixin(value = ManaItemHandler.class, remap = false)
abstract class ManaRequests {

    @Inject(method = "requestMana", at = @At("RETURN"), cancellable = true, require = 1)
    private static void appliedbotania$request(ItemStack stack, EntityPlayer player, int amount, boolean remove,
        CallbackInfoReturnable<Integer> result) {
        int received = result.getReturnValue();
        if (amount > received) result
            .setReturnValue(received + WirelessManaRequests.request(stack, player, amount - received, remove, false));
    }

    @Inject(method = "requestManaExact", at = @At("RETURN"), cancellable = true, require = 1)
    private static void appliedbotania$requestExact(ItemStack stack, EntityPlayer player, int amount, boolean remove,
        CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValue() && amount > 0
            && WirelessManaRequests.request(stack, player, amount, remove, true) == amount) result.setReturnValue(true);
    }
}
