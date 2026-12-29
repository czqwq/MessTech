package com.MessTech.common.mixin.late;

import java.util.function.Supplier;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import gregtech.common.tileentities.machines.multi.nanochip.util.CircuitCalibration;
import gregtech.common.tileentities.machines.multi.nanochip.util.CircuitComponent;

@Mixin(value = CircuitComponent.class, remap = false)
public interface CircuitComponentInvoker {

    @Invoker("<init>")
    static CircuitComponent messtech$create(String name, int ordinal, int id, String key, Supplier<ItemStack> real,
        Supplier<CircuitComponent> source, boolean processed, CircuitCalibration calibration) {
        throw new AssertionError();
    }
}
