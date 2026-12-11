package com.MessTech.common.mixin.late;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.MessTech.common.machine.AIC.assembly.AssemblyMETransaction;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import appeng.api.networking.energy.IEnergySource;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEStack;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import gregtech.common.tileentities.machines.MTEHatchInputME;

@Mixin(value = { MTEHatchInputBusME.class, MTEHatchInputME.class }, remap = false)
public abstract class MixinMEHatch_AssemblyTransaction {

    @WrapOperation(
        method = "endRecipeProcessing",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/util/Platform;poweredExtraction(Lappeng/api/networking/energy/IEnergySource;Lappeng/api/storage/IMEInventory;Lappeng/api/storage/data/IAEStack;Lappeng/api/networking/security/BaseActionSource;)Lappeng/api/storage/data/IAEStack;"))
    private <T extends IAEStack<T>> T messtech$recordWithdrawal(IEnergySource energy, IMEInventory<T> inventory,
        T request, BaseActionSource source, Operation<T> original) {
        T extracted = original.call(energy, inventory, request, source);
        AssemblyMETransaction.record(inventory, extracted, source);
        return extracted;
    }
}
