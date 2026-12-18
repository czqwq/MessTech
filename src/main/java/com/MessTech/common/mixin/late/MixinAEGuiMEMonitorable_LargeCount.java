package com.MessTech.common.mixin.late;

import java.math.BigInteger;
import java.text.NumberFormat;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.MessTech.common.ae.AELargeCount;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import appeng.api.storage.data.IAEStack;
import appeng.client.gui.implementations.GuiMEMonitorable;

@Mixin(value = GuiMEMonitorable.class, remap = false)
public abstract class MixinAEGuiMEMonitorable_LargeCount {

    @WrapOperation(
        method = "handleItemTooltip",
        at = @At(value = "INVOKE", target = "Ljava/text/NumberFormat;format(J)Ljava/lang/String;"))
    private String messtech$formatExactCount(NumberFormat format, long amount, Operation<String> original,
        @Local(name = "aes") IAEStack<?> stack) {
        BigInteger exact = AELargeCount.large(stack);
        return exact == null ? original.call(format, amount) : format.format(exact);
    }
}
