package com.MessTech.common.mixin.late;

import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.MessTech.common.potion.MTSustenanceEffects;

import squeek.applecore.api_impl.AppleCoreAccessorMutatorImpl;

/** AppleCore's generated field accessors bypass FoodStats methods, so guard its public mutation API as well. */
@Mixin(value = AppleCoreAccessorMutatorImpl.class, remap = false)
public abstract class MixinAppleCoreMutator_Nourishment {

    @Inject(method = "setHunger", at = @At("HEAD"), cancellable = true, require = 1)
    private void messTech$preserveHunger(EntityPlayer player, int hunger, CallbackInfo ci) {
        if (hunger < player.getFoodStats()
            .getFoodLevel() && MTSustenanceEffects.preservesFood(player)) ci.cancel();
    }

    @Inject(method = "setSaturation", at = @At("HEAD"), cancellable = true, require = 1)
    private void messTech$preserveSaturation(EntityPlayer player, float saturation, CallbackInfo ci) {
        if (saturation < player.getFoodStats()
            .getSaturationLevel() && MTSustenanceEffects.preservesFood(player)) ci.cancel();
    }
}
