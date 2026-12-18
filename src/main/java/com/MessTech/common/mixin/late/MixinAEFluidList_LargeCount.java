package com.MessTech.common.mixin.late;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.MessTech.common.ae.AELargeCount;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import appeng.api.storage.data.IAEFluidStack;
import appeng.util.item.FluidList;

@Mixin(value = FluidList.class, remap = false)
public abstract class MixinAEFluidList_LargeCount {

    @WrapOperation(
        method = "addStorage(Lappeng/api/storage/data/IAEFluidStack;)V",
        at = @At(value = "INVOKE", target = "Lappeng/api/storage/data/IAEFluidStack;incStackSize(J)V"))
    private void messtech$mergeStorage(IAEFluidStack target, long amount, Operation<Void> original,
        IAEFluidStack source) {
        AELargeCount.add(target, source);
    }
}
