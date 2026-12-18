package com.MessTech.common.machine.steam;

import static gregtech.api.enums.TierEU.RECIPE_LV;
import static gregtech.api.enums.TierEU.RECIPE_MV;
import static gregtech.api.recipe.RecipeMaps.assemblerRecipes;
import static gregtech.api.util.GTRecipeBuilder.INGOTS;
import static gregtech.api.util.GTRecipeBuilder.SECONDS;

import com.MessTech.common.items.MTItemList;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gtPlusPlus.xmod.gregtech.api.enums.GregtechItemList;

public final class MTSteamRecipes {

    private MTSteamRecipes() {}

    public static void load() {
        controller(ItemList.Machine_LV_Extruder, MTItemList.MTSteamExtruder);
        controller(ItemList.Machine_LV_Bender, MTItemList.MTSteamBender);
        controller(ItemList.Machine_LV_Assembler, MTItemList.MTSteamAssembler);
        controller(ItemList.Machine_LV_CircuitAssembler, MTItemList.MTSteamCircuitAssembler);
        controller(ItemList.Machine_LV_Lathe, MTItemList.MTSteamLathe);
        controller(ItemList.Machine_LV_Cutter, MTItemList.MTSteamCutter);
        controller(ItemList.Machine_LV_Extractor, MTItemList.MTSteamExtractor);
        controller(ItemList.Machine_LV_FluidExtractor, MTItemList.MTSteamFluidExtractor);
        controller(ItemList.Machine_LV_Hammer, MTItemList.MTSteamForgeHammer);
        controller(ItemList.Machine_LV_Macerator, MTItemList.MTSteamMacerator);
        controller(ItemList.Machine_LV_AlloySmelter, MTItemList.MTSteamAlloySmelter);
        controller(ItemList.Machine_LV_ChemicalBath, MTItemList.MTSteamChemicalBath);
        controller(ItemList.Machine_LV_FluidSolidifier, MTItemList.MTSteamFluidSolidifier);
        controller(ItemList.Machine_LV_Sifter, MTItemList.MTSteamSifter);
        controller(ItemList.Machine_LV_ThermalCentrifuge, MTItemList.MTSteamThermalCentrifuge);
        controller(ItemList.Machine_LV_Centrifuge, MTItemList.MTSteamCentrifuge);
        controller(ItemList.Machine_LV_FluidHeater, MTItemList.MTSteamFluidHeater);
        controller(ItemList.Machine_LV_Compressor, MTItemList.MTSteamCompressor);
        controller(ItemList.Machine_LV_E_Furnace, MTItemList.MTSteamFurnace);
        controller(ItemList.Machine_LV_OreWasher, MTItemList.MTSteamOreWasher);

        // Each upgrade can be assembled with the previous steam hatch tier.
        GTValues.RA.stdBuilder()
            .itemInputs(
                GregtechItemList.Hatch_Input_Steam.get(2),
                ItemList.Casing_SolidSteel.get(1),
                ItemList.Casing_Pipe_Steel.get(2),
                ItemList.Steam_Regulator_LV.get(2))
            .fluidInputs(Materials.Tin.getMolten(2 * INGOTS))
            .itemOutputs(MTItemList.MTLargeSteamInputHatch.get(1))
            .duration(30 * SECONDS)
            .eut(RECIPE_LV)
            .addTo(assemblerRecipes);

        GTValues.RA.stdBuilder()
            .itemInputs(
                MTItemList.MTLargeSteamInputHatch.get(4),
                ItemList.Casing_CleanStainlessSteel.get(2),
                ItemList.Casing_Pipe_Steel.get(4),
                ItemList.Steam_Regulator_MV.get(2))
            .fluidInputs(Materials.SolderingAlloy.getMolten(4 * INGOTS))
            .itemOutputs(MTItemList.MTHugeSteamInputHatch.get(1))
            .duration(60 * SECONDS)
            .eut(RECIPE_MV)
            .addTo(assemblerRecipes);
    }

    private static void controller(ItemList core, MTItemList controller) {
        GTValues.RA.stdBuilder()
            .itemInputs(
                core.get(1),
                ItemList.Casing_BronzePlatedBricks.get(4),
                ItemList.Casing_Gearbox_Bronze.get(2),
                ItemList.Casing_Pipe_Bronze.get(2),
                ItemList.Steam_Valve_LV.get(2))
            .fluidInputs(Materials.Tin.getMolten(2 * INGOTS))
            .itemOutputs(controller.get(1))
            .duration(30 * SECONDS)
            .eut(RECIPE_LV)
            .addTo(assemblerRecipes);
    }
}
