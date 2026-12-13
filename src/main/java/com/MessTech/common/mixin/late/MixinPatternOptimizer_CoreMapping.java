package com.MessTech.common.mixin.late;

import net.minecraft.inventory.IInventory;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.MessTech.common.machine.hatch.MTPatternIntegrationCore;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import appeng.api.util.IInterfaceViewable;
import appeng.container.implementations.ContainerOptimizePatterns;

@Mixin(value = ContainerOptimizePatterns.class, remap = false)
public abstract class MixinPatternOptimizer_CoreMapping {

    @WrapOperation(
        method = { "setResult", "optimizePatterns" },
        at = @At(
            value = "INVOKE",
            target = "Lappeng/api/util/IInterfaceViewable;getPatterns()Lnet/minecraft/inventory/IInventory;"))
    private IInventory messtech$mapping(IInterfaceViewable machine, Operation<IInventory> original) {
        return machine instanceof MTPatternIntegrationCore core ? core.optimizationInventory() : original.call(machine);
    }
}
