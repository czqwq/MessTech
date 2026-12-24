package com.MessTech.common.machine.omega;

import java.util.function.ToIntFunction;
import java.util.function.UnaryOperator;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import com.MessTech.common.machine.OmegaCraftingBase;

import gregtech.api.util.FluidEjectionHelper;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.ItemEjectionHelper;
import gregtech.api.util.VoidProtectionHelper;

/** Output protection for the collider's independently completing Beam Craft tasks. */
public final class OmegaOutput {

    private OmegaOutput() {}

    /** Check the worst possible roll per recipe before spending materials or rolling the actual batch. */
    public static int limit(OmegaCraftingBase machine, GTRecipe recipe, int candidate) {
        if (candidate <= 0) return 0;
        return new VoidProtectionHelper().setMachine(machine, true, true)
            .setItemOutputs(recipe.mOutputs)
            .setFluidOutputs(recipe.mFluidOutputs)
            .setOutputChanceGetter(recipe::getOutputChance)
            .setFluidOutputChanceGetter(recipe::getFluidOutputChance)
            .setMaxParallel(candidate)
            .build()
            .getMaxParallel();
    }

    /**
     * Another worker may have filled the same output since the recipe check. Older saves can also contain
     * batches larger than all empty hatches combined. Keep only the undelivered portion in the task's existing
     * NBT-backed arrays, replacing each stack after its transaction commits.
     */
    public static boolean eject(OmegaCraftingBase machine, ItemStack[] items, FluidStack[] fluids) {
        boolean itemsDone = deliver(items, stack -> stack.stackSize, stack -> {
            ItemStack remaining = stack.copy();
            ItemEjectionHelper output = new ItemEjectionHelper(machine.getOutputBusses(), true);
            if (output.ejectStack(remaining) > 0) {
                output.commit();
                machine.markDirty();
            }
            return remaining;
        });
        boolean fluidsDone = deliver(fluids, stack -> stack.amount, stack -> {
            FluidStack remaining = stack.copy();
            FluidEjectionHelper output = new FluidEjectionHelper(machine.getOutputHatches(fluids), true);
            if (output.ejectStack(remaining) > 0) {
                output.commit();
                machine.markDirty();
            }
            return remaining;
        });
        return itemsDone && fluidsDone;
    }

    static <T> boolean deliver(T[] outputs, ToIntFunction<T> amount, UnaryOperator<T> transfer) {
        if (outputs == null) return true;
        boolean complete = true;
        for (int i = 0; i < outputs.length; i++) {
            if (outputs[i] == null || amount.applyAsInt(outputs[i]) <= 0) continue;
            T remaining = transfer.apply(outputs[i]);
            if (amount.applyAsInt(remaining) <= 0) outputs[i] = null;
            else {
                outputs[i] = remaining;
                complete = false;
            }
        }
        return complete;
    }
}
