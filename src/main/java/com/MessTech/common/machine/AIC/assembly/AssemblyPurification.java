package com.MessTech.common.machine.AIC.assembly;

import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.metadata.PurificationPlantBaseChanceKey;
import gregtech.api.util.GTRecipe;
import gregtech.common.tileentities.machines.multi.purification.MTEPurificationUnitClarifier;

/** Unboosted purification cycles. The workflow only promises outputs listed in the native recipe. */
final class AssemblyPurification {

    private static final int SCALE = 10_000;

    private AssemblyPurification() {}

    static boolean isPool(RecipeMap<?> pool) {
        return pool == RecipeMaps.purificationClarifierRecipes || pool == RecipeMaps.purificationOzonationRecipes
            || pool == RecipeMaps.purificationFlocculationRecipes
            || pool == RecipeMaps.purificationPhAdjustmentRecipes
            || pool == RecipeMaps.purificationPlasmaHeatingRecipes
            || pool == RecipeMaps.purificationUVTreatmentRecipes
            || pool == RecipeMaps.purificationDegasifierRecipes
            || pool == RecipeMaps.purificationParticleExtractionRecipes;
    }

    static boolean supported(RecipeMap<?> pool, GTRecipe recipe) {
        if (!isPool(pool)) return recipe.getMetadata(PurificationPlantBaseChanceKey.INSTANCE) == null;
        return successChance(pool, recipe) > 0;
    }

    private static int successChance(RecipeMap<?> pool, GTRecipe recipe) {
        // Grades 4-8 need live pH, temperature, lens, gas or quark events. Their water-only recipes are incomplete.
        if (pool != RecipeMaps.purificationClarifierRecipes && pool != RecipeMaps.purificationOzonationRecipes
            && pool != RecipeMaps.purificationFlocculationRecipes) return 0;
        int success = basisPoints(recipe.getMetadataOrDefault(PurificationPlantBaseChanceKey.INSTANCE, 0f));
        if (success == 0) return 0;
        for (int i = 0; i < recipe.mOutputs.length; i++)
            if (combinedChance(success, recipe.getOutputChance(i)) < 0) return 0;
        for (int i = 0; i < recipe.mFluidOutputs.length; i++)
            if (combinedChance(success, recipe.getFluidOutputChance(i)) < 0) return 0;
        return success;
    }

    static int basisPoints(float percent) {
        if (!(percent > 0 && percent <= 100)) return 0;
        int chance = Math.round(percent * 100);
        return chance / 100f == percent ? chance : 0;
    }

    /** A slot rolls only on a successful cycle. Refuse fractions finer than the workflow's chance representation. */
    static int combinedChance(int success, int slot) {
        if (success < 0 || success > SCALE || slot < 0 || slot > SCALE) return -1;
        int product = success * slot;
        return product % SCALE == 0 ? product / SCALE : -1;
    }

    static GTRecipe accountingRecipe(RecipeMap<?> pool, GTRecipe recipe) {
        // The editor previews rejected recipes too. Never preview a dynamic recipe as guaranteed water.
        int success = successChance(pool, recipe);
        GTRecipe copy = recipe.copy();
        copy.mOutputChances = new int[copy.mOutputs.length];
        copy.mFluidOutputChances = new int[copy.mFluidOutputs.length];
        for (int i = 0; i < copy.mOutputs.length; i++)
            copy.mOutputChances[i] = combinedChance(success, recipe.getOutputChance(i));
        for (int i = 0; i < copy.mFluidOutputs.length; i++)
            copy.mFluidOutputChances[i] = combinedChance(success, recipe.getFluidOutputChance(i));
        if (pool == RecipeMaps.purificationClarifierRecipes && copy.mInputs.length > 0) {
            // The filter rolls at cycle start, independently of whether the water is successfully purified.
            copy.mInputChances = new int[copy.mInputs.length];
            copy.mInputChances[0] = basisPoints(MTEPurificationUnitClarifier.FILTER_DAMAGE_RATE);
            for (int i = 1; i < copy.mInputs.length; i++) copy.mInputChances[i] = recipe.getInputChance(i);
        }
        return copy;
    }
}
