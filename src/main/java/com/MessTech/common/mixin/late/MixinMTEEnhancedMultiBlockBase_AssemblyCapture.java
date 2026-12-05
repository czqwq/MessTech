package com.MessTech.common.mixin.late;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.MessTech.common.machine.AIC.assembly.AssemblyStructureCapture;

import gregtech.api.metatileentity.implementations.MTEEnhancedMultiBlockBase;

@Mixin(value = MTEEnhancedMultiBlockBase.class, remap = false)
public abstract class MixinMTEEnhancedMultiBlockBase_AssemblyCapture {

    @Inject(method = "buildPiece", at = @At("HEAD"), cancellable = true)
    private void messtech$captureAssemblyStructure(String piece, ItemStack trigger, boolean hintsOnly,
        int horizontalOffset, int verticalOffset, int depthOffset, CallbackInfoReturnable<Boolean> callback) {
        if (AssemblyStructureCapture.record(this, piece, trigger, horizontalOffset, verticalOffset, depthOffset)) {
            callback.setReturnValue(true);
        }
    }
}
