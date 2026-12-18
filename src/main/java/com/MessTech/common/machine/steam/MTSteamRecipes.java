package com.MessTech.common.machine.steam;

import static gregtech.api.enums.TierEU.RECIPE_LV;
import static gregtech.api.enums.TierEU.RECIPE_MV;
import static gregtech.api.recipe.RecipeMaps.assemblerRecipes;
import static gregtech.api.util.GTRecipeBuilder.INGOTS;
import static gregtech.api.util.GTRecipeBuilder.SECONDS;

import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;

import com.MessTech.common.items.MTItemList;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTOreDictUnificator;
import gtPlusPlus.xmod.gregtech.api.enums.GregtechItemList;

public final class MTSteamRecipes {

    private MTSteamRecipes() {}

    public static void load() {
        // The steam assembler is the only crafting-table starter; it runs the LV assembler recipes below.
        steamAssembler();

        // Only steam-era parts are used here: bronze plates, gears, frames and casings plus vanilla blocks/glass.
        controller(
            MTItemList.MTSteamExtruder,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(2),
            new ItemStack(Blocks.iron_block, 2),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamBender,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(1),
            ItemList.Casing_Pipe_Bronze.get(2),
            new ItemStack(Blocks.iron_block, 1),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamCircuitAssembler,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(1),
            new ItemStack(Blocks.redstone_block, 2),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamLathe,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(1),
            new ItemStack(Blocks.iron_block, 1),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamCutter,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(1),
            new ItemStack(Blocks.iron_block, 2),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamExtractor,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(1),
            new ItemStack(Blocks.iron_block, 3),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamFluidExtractor,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(1),
            ItemList.Casing_Pipe_Bronze.get(3),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamForgeHammer,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(2),
            new ItemStack(Blocks.iron_block, 4),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamMacerator,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 4),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(2),
            new ItemStack(Blocks.iron_block, 2),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamAlloySmelter,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Firebox_Bronze.get(2),
            new ItemStack(Blocks.iron_block, 1),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamChemicalBath,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(1),
            ItemList.Casing_Pipe_Bronze.get(2),
            new ItemStack(Blocks.glass, 2),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamFluidSolidifier,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(1),
            ItemList.Casing_Pipe_Bronze.get(3),
            new ItemStack(Blocks.iron_block, 2),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamSifter,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(2),
            ItemList.Casing_Pipe_Bronze.get(1),
            new ItemStack(Blocks.iron_block, 2),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamThermalCentrifuge,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(2),
            new ItemStack(Blocks.iron_block, 3),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamCentrifuge,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(2),
            new ItemStack(Blocks.iron_block, 1),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamFluidHeater,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Firebox_Bronze.get(2),
            ItemList.Casing_Pipe_Bronze.get(2),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamCompressor,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(1),
            new ItemStack(Blocks.iron_block, 4),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamFurnace,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Firebox_Bronze.get(3),
            new ItemStack(Blocks.iron_block, 2),
            ItemList.Casing_BronzePlatedBricks.get(2));

        controller(
            MTItemList.MTSteamOreWasher,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_Gearbox_Bronze.get(1),
            ItemList.Casing_Pipe_Bronze.get(4),
            ItemList.Casing_BronzePlatedBricks.get(2));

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

    /** Only the steam assembler is available from a crafting table; the rest stay LV assembler recipes. */
    private static void steamAssembler() {
        GTModHandler.addCraftingRecipe(
            MTItemList.MTSteamAssembler.get(1),
            new Object[] { "PFP", "GCG", "PBP", 'P', OrePrefixes.plate.get(Materials.Bronze), 'F',
                OrePrefixes.frameGt.get(Materials.Bronze), 'G', OrePrefixes.gearGt.get(Materials.Bronze), 'C',
                ItemList.Casing_BronzePlatedBricks.get(1), 'B', new ItemStack(Blocks.iron_block) });
    }

    private static void controller(MTItemList controller, ItemStack... inputs) {
        GTValues.RA.stdBuilder()
            .itemInputs(inputs)
            .itemOutputs(controller.get(1))
            .duration(30 * SECONDS)
            .eut(RECIPE_LV)
            .addTo(assemblerRecipes);
    }

    private static ItemStack part(OrePrefixes prefix, Materials material, int amount) {
        return GTOreDictUnificator.get(prefix, material, amount);
    }
}
