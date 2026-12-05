package com.MessTech.common.recipe;

import net.minecraft.item.ItemStack;

import com.MessTech.common.items.MTItemList;
import com.MessTech.common.items.MTItems;

import appeng.api.AEApi;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.enums.TierEU;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTOreDictUnificator;

/** MessTech recipes for the AIC workflow module and its two dedicated hatches. */
public final class MTAssemblyModuleRecipes {

    private MTAssemblyModuleRecipes() {}

    public static void load() {
        GTValues.RA.stdBuilder()
            .itemInputs(
                GTOreDictUnificator.get(OrePrefixes.plate, Materials.Titanium, 2),
                GTOreDictUnificator.get(OrePrefixes.circuit, Materials.IV, 1),
                ItemList.Sensor_IV.get(1))
            .fluidInputs(Materials.SolderingAlloy.getMolten(144))
            .itemOutputs(new ItemStack(MTItems.processingModule))
            .duration(200)
            .eut(TierEU.RECIPE_IV)
            .addTo(RecipeMaps.assemblerRecipes);
        GTValues.RA.stdBuilder()
            .itemInputs(
                ItemList.Hull_LuV.get(1),
                ItemList.Automation_ChestBuffer_LuV.get(1),
                GTOreDictUnificator.get(OrePrefixes.circuit, Materials.LuV, 4),
                ItemList.Robot_Arm_LuV.get(2))
            .fluidInputs(Materials.SolderingAlloy.getMolten(576))
            .itemOutputs(MTItemList.MTProcessingModuleHatch.get(1))
            .duration(400)
            .eut(TierEU.RECIPE_LuV)
            .addTo(RecipeMaps.assemblerRecipes);
        GTValues.RA.stdBuilder()
            .itemInputs(
                ItemList.Hull_LuV.get(1),
                AEApi.instance()
                    .definitions()
                    .blocks()
                    .iface()
                    .maybeStack(4)
                    .get(),
                GTOreDictUnificator.get(OrePrefixes.circuit, Materials.LuV, 4),
                ItemList.Emitter_LuV.get(2))
            .fluidInputs(Materials.SolderingAlloy.getMolten(576))
            .itemOutputs(MTItemList.MTAssemblyUplinkHatch.get(1))
            .duration(400)
            .eut(TierEU.RECIPE_LuV)
            .addTo(RecipeMaps.assemblerRecipes);
        GTValues.RA.stdBuilder()
            .itemInputs(
                ItemList.Hull_UV.get(1),
                ItemList.Machine_IV_Assembler.get(16),
                MTItemList.MTProcessingModuleHatch.get(4),
                MTItemList.MTAssemblyUplinkHatch.get(4),
                GTOreDictUnificator.get(OrePrefixes.circuit, Materials.UV, 16),
                ItemList.Field_Generator_UV.get(4))
            .fluidInputs(Materials.SolderingAlloy.getMolten(2304))
            .itemOutputs(MTItemList.MTAICAssemblyModule.get(1))
            .duration(1200)
            .eut(TierEU.RECIPE_UV)
            .addTo(RecipeMaps.assemblerRecipes);
    }
}
