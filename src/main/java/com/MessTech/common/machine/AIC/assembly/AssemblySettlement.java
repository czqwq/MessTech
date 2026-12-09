package com.MessTech.common.machine.AIC.assembly;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;

import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTRecipe;

/** Box buildRecipe/ItemOnBox/FluidOnBox settlement without int clipping or loss of NBT identity. */
public final class AssemblySettlement {

    private static final BigInteger CHANCE_SCALE = BigInteger.valueOf(10000);
    private final Map<IAEStack<?>, BigInteger> inputs = new LinkedHashMap<>();
    private final Map<IAEStack<?>, BigInteger> outputs = new LinkedHashMap<>();

    public record Result(AssemblyResources inputs, AssemblyResources outputs) {}

    public void add(GTRecipe recipe, long operations, boolean legacyRounding) {
        for (int i = 0; i < recipe.mInputs.length; i++) {
            ItemStack item = recipe.mInputs[i];
            if (item != null) add(
                inputs,
                AEItemStack.create(item),
                item.stackSize,
                operations,
                recipe.getInputChance(i),
                legacyRounding);
        }
        for (int i = 0; i < recipe.mOutputs.length; i++) {
            ItemStack item = recipe.mOutputs[i];
            if (item != null) add(
                outputs,
                AEItemStack.create(item),
                item.stackSize,
                operations,
                recipe.getOutputChance(i),
                legacyRounding);
        }
        for (int i = 0; i < recipe.mFluidInputs.length; i++) {
            var fluid = recipe.mFluidInputs[i];
            if (fluid != null) add(
                inputs,
                AEFluidStack.create(fluid),
                fluid.amount,
                operations,
                recipe.getFluidInputChance(i),
                legacyRounding);
        }
        for (int i = 0; i < recipe.mFluidOutputs.length; i++) {
            var fluid = recipe.mFluidOutputs[i];
            if (fluid != null) add(
                outputs,
                AEFluidStack.create(fluid),
                fluid.amount,
                operations,
                recipe.getFluidOutputChance(i),
                legacyRounding);
        }
    }

    private static void add(Map<IAEStack<?>, BigInteger> target, IAEStack<?> resource, int amount, long operations,
        int chance, boolean legacyRounding) {
        if (resource == null || amount <= 0 || chance <= 0) return;
        BigInteger numerator = BigInteger.valueOf(amount)
            .multiply(BigInteger.valueOf(operations))
            .multiply(BigInteger.valueOf(chance));
        // Version-one snapshots rounded each native slot, rather than completing probability batches.
        if (legacyRounding) numerator = numerator.divide(CHANCE_SCALE)
            .multiply(CHANCE_SCALE);
        if (numerator.signum() == 0) return;
        IAEStack<?> identity = resource.copy()
            .setStackSize(1);
        target.merge(identity, numerator, BigInteger::add);
    }

    public Result finish() {
        Map<IAEStack<?>, BigInteger> required = rounded(inputs);
        Map<IAEStack<?>, BigInteger> produced = rounded(outputs);
        // Prefer exact identity matches before spending interchangeable circuit outputs.
        for (var input : required.entrySet()) {
            BigInteger returned = produced.getOrDefault(input.getKey(), BigInteger.ZERO);
            BigInteger common = input.getValue()
                .min(returned);
            input.setValue(
                input.getValue()
                    .subtract(common));
            if (common.signum() > 0) produced.put(input.getKey(), returned.subtract(common));
        }
        List<Map.Entry<IAEStack<?>, BigInteger>> circuitOutputs = new ArrayList<>();
        for (var output : produced.entrySet()) {
            if (output.getValue()
                .signum() > 0 && output.getKey() instanceof IAEItemStack item
                && isCircuit(item)) circuitOutputs.add(output);
        }
        for (var input : required.entrySet()) {
            if (input.getValue()
                .signum() == 0 || !(input.getKey() instanceof IAEItemStack itemInput)) continue;
            for (var output : circuitOutputs) {
                if (output.getValue()
                    .signum() == 0 || !equivalentCircuit(itemInput, (IAEItemStack) output.getKey())) continue;
                BigInteger common = input.getValue()
                    .min(output.getValue());
                input.setValue(
                    input.getValue()
                        .subtract(common));
                output.setValue(
                    output.getValue()
                        .subtract(common));
                if (input.getValue()
                    .signum() == 0) break;
            }
        }
        return new Result(resources(required), resources(produced));
    }

    private static Map<IAEStack<?>, BigInteger> rounded(Map<IAEStack<?>, BigInteger> numerators) {
        Map<IAEStack<?>, BigInteger> result = new LinkedHashMap<>();
        numerators.forEach((resource, numerator) -> {
            BigInteger amount = numerator.divide(CHANCE_SCALE);
            if (amount.signum() > 0) result.put(resource, amount);
        });
        return result;
    }

    private static boolean equivalentCircuit(IAEItemStack input, IAEItemStack output) {
        ItemStack itemInput = input.getItemStack();
        ItemStack itemOutput = output.getItemStack();
        itemInput.stackSize = itemOutput.stackSize = 1;
        // Box ignores NBT for all items. Keep data sticks, programmed items and tagged fluids distinct here.
        if (!ItemStack.areItemStackTagsEqual(itemInput, itemOutput)) return false;
        return GTOreDictUnificator.isInputStackEqual(itemInput, GTOreDictUnificator.get(itemOutput));
    }

    private static boolean isCircuit(IAEItemStack output) {
        ItemStack item = output.getItemStack();
        var association = GTOreDictUnificator.getAssociation(item);
        return item.getUnlocalizedName()
            .startsWith("item.Circuit") || association != null && association.mPrefix == OrePrefixes.circuit;
    }

    private static AssemblyResources resources(Map<IAEStack<?>, BigInteger> amounts) {
        AssemblyResources result = new AssemblyResources();
        amounts
            .forEach((resource, amount) -> { if (amount.signum() > 0) result.add(resource, amount.longValueExact()); });
        return result;
    }
}
