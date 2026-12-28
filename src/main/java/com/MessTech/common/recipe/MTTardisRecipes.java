package com.MessTech.common.recipe;

import static goodgenerator.api.recipe.GoodGeneratorRecipeMaps.componentAssemblyLineRecipes;
import static gregtech.api.enums.TierEU.RECIPE_MAX;
import static gregtech.api.util.GTRecipeBuilder.HOURS;
import static gregtech.api.util.GTRecipeBuilder.INGOTS;
import static gregtech.api.util.GTRecipeConstants.COAL_CASING_TIER;
import static gregtech.api.util.GTUtility.copyAmountUnsafe;

import com.MessTech.common.items.MTItemList;

import gregtech.api.casing.Casings;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.util.GTOreDictUnificator;
import tectech.thing.CustomItemList;

final class MTTardisRecipes {

    private MTTardisRecipes() {}

    static void load() {
        // Use all twelve component assembly line inputs. Preserve bulk stack sizes above 64.
        GTValues.RA.stdBuilder()
            .itemInputsUnsafe(
                CustomItemList.Machine_Multi_EyeOfHarmony.get(16),
                GTOreDictUnificator.get(OrePrefixes.frameGt, Materials.MHDCSM, 64),
                Casings.InfiniteSpacetimeEnergyBoundaryCasing.toStack(64),
                ItemList.Field_Generator_UXV.get(64),
                copyAmountUnsafe(512, Casings.GallifreyanTimeDilationFieldGenerator.toStack(1)),
                copyAmountUnsafe(512, Casings.GallifreyanSpacetimeCompressionFieldGenerator.toStack(1)),
                copyAmountUnsafe(512, Casings.GallifreyanStabilisationFieldGenerator.toStack(1)),
                copyAmountUnsafe(256, Materials.Eternity.getNanite(1)),
                copyAmountUnsafe(256, Materials.Universium.getNanite(1)),
                copyAmountUnsafe(16_384, ItemList.EnergisedTesseract.get(1)),
                copyAmountUnsafe(1_024, GTOreDictUnificator.get(OrePrefixes.circuit, Materials.UXV, 1)),
                copyAmountUnsafe(1_024, CustomItemList.eM_Ultimate_Containment_Advanced.get(1)))
            .fluidInputs(
                Materials.UUMatter.getFluid(2_000_000_000),
                Materials.Eternity.getMolten(524_288 * INGOTS),
                Materials.Universium.getMolten(524_288 * INGOTS),
                Materials.SpaceTime.getMolten(524_288 * INGOTS))
            .itemOutputs(MTItemList.MTTardisBoxStandard.get(1))
            .eut(RECIPE_MAX)
            .duration(24 * HOURS)
            .metadata(COAL_CASING_TIER, VoltageIndex.UXV)
            .addTo(componentAssemblyLineRecipes);
    }
}
