package com.MessTech.common.recipe;

import static gregtech.api.enums.TierEU.RECIPE_UMV;
import static gregtech.api.recipe.RecipeMaps.assemblerRecipes;
import static gregtech.api.util.GTRecipeBuilder.INGOTS;
import static gregtech.api.util.GTRecipeBuilder.MINUTES;

import com.MessTech.common.items.MTItemList;
import com.MessTech.init.Config;

import gregtech.api.casing.Casings;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import tectech.thing.CustomItemList;

final class MTTardisRecipes {

    private MTTardisRecipes() {}

    static void load() {
        if (!Config.general.ENABLE_EXTENDED_HEIGHT) {
            GTValues.RA.stdBuilder()
                .itemInputs(
                    CustomItemList.Machine_Multi_EyeOfHarmony.get(8),
                    Casings.GallifreyanTimeDilationFieldGenerator.toStack(64),
                    Casings.GallifreyanSpacetimeCompressionFieldGenerator.toStack(64),
                    Casings.GallifreyanStabilisationFieldGenerator.toStack(64),
                    Casings.InfiniteSpacetimeEnergyBoundaryCasing.toStack(64),
                    ItemList.Field_Generator_UMV.get(16))
                .circuit(23)
                .fluidInputs(Materials.SpaceTime.getMolten(128 * INGOTS))
                .itemOutputs(MTItemList.MTTardisBox.get(1))
                .eut(RECIPE_UMV)
                .duration(32 * MINUTES)
                .addTo(assemblerRecipes);
        }
    }
}
