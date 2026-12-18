package com.MessTech.common.mixin.late;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.MessTech.common.ae.AELargeCount;

import appeng.util.Platform;

@Mixin(value = Platform.class, remap = false)
public abstract class MixinAEPlatform_QuantityDivision {

    @Inject(method = "ceilDiv", at = @At("HEAD"), cancellable = true)
    private static void messtech$divideQuantity(long amount, long divisor, CallbackInfoReturnable<Long> cir) {
        if (amount >= 0 && divisor > 0) cir.setReturnValue(AELargeCount.ceilDiv(amount, divisor));
    }
}
