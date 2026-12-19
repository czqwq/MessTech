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

        // Seven distinct inputs fit two steam buses. Counts alone cannot distinguish assembler recipes.
        controller(MTItemList.MTSteamExtruder, gearbox(2), iron(2), copper(4));
        controller(MTItemList.MTSteamBender, gearbox(1), iron(1), pipe(2));
        controller(MTItemList.MTSteamCircuitAssembler, gearbox(1), copper(8), new ItemStack(Blocks.redstone_block, 2));
        controller(MTItemList.MTSteamLathe, gearbox(1), iron(1), rod(8));
        controller(MTItemList.MTSteamCutter, gearbox(1), iron(2), new ItemStack(Blocks.glass, 2));
        controller(MTItemList.MTSteamExtractor, pipe(2), iron(3), copper(4));
        controller(MTItemList.MTSteamFluidExtractor, pipe(3), firebox(1), new ItemStack(Blocks.glass, 2));
        controller(MTItemList.MTSteamForgeHammer, gearbox(2), iron(4), firebox(1));
        controller(MTItemList.MTSteamMacerator, gearbox(2), iron(2), new ItemStack(Blocks.stone, 4));
        controller(MTItemList.MTSteamAlloySmelter, firebox(2), iron(1), copper(6));
        controller(MTItemList.MTSteamChemicalBath, gearbox(1), pipe(2), new ItemStack(Blocks.glass, 2));
        controller(MTItemList.MTSteamFluidSolidifier, pipe(3), iron(2), new ItemStack(Blocks.glass, 2));
        controller(MTItemList.MTSteamSifter, gearbox(2), rod(8), new ItemStack(Blocks.glass, 2));
        controller(MTItemList.MTSteamThermalCentrifuge, gearbox(2), firebox(2), pipe(2));
        controller(MTItemList.MTSteamCentrifuge, gearbox(2), rod(8), pipe(2));
        controller(MTItemList.MTSteamFluidHeater, firebox(2), pipe(2), copper(8));
        controller(MTItemList.MTSteamCompressor, iron(4), rod(8), pipe(2));
        controller(MTItemList.MTSteamFurnace, firebox(3), iron(2), new ItemStack(Blocks.brick_block, 4));
        controller(MTItemList.MTSteamOreWasher, pipe(4), copper(4), new ItemStack(Blocks.glass, 4));

        // Upgrades reuse the previous controller. The pressure vessel itself sets the material requirement.
        controller(MTItemList.MTSteamBoilerBronze, ItemList.Machine_Bronze_Boiler.get(1), firebox(2), pipe(2));
        upgradeBoiler(MTItemList.MTSteamBoilerBronze, MTItemList.MTSteamBoilerSteel, 2);
        upgradeBoiler(MTItemList.MTSteamBoilerSteel, MTItemList.MTSteamBoilerStainlessSteel, 4);
        upgradeBoiler(MTItemList.MTSteamBoilerStainlessSteel, MTItemList.MTSteamBoilerTitanium, 6);
        upgradeBoiler(MTItemList.MTSteamBoilerTitanium, MTItemList.MTSteamBoilerTungstenSteel, 8);

        assemble(
            MTItemList.MTSteamOutputHatch,
            GregtechItemList.Hatch_Input_Steam.get(1),
            pipe(2),
            copper(4),
            ItemList.Casing_BronzePlatedBricks.get(2));
        wirelessHatch(MTItemList.MTSteamOutputHatch, MTItemList.MTSteamWirelessUploadHatch);
        wirelessHatch(MTItemList.MTLargeSteamInputHatch, MTItemList.MTSteamWirelessDownloadHatch);
        MTSteamGoggles.addRecipe();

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

    private static void controller(MTItemList output, ItemStack first, ItemStack second, ItemStack third) {
        assemble(
            output,
            part(OrePrefixes.plate, Materials.Bronze, 4),
            part(OrePrefixes.gearGt, Materials.Bronze, 2),
            part(OrePrefixes.frameGt, Materials.Bronze, 2),
            ItemList.Casing_BronzePlatedBricks.get(2),
            first,
            second,
            third);
    }

    private static void upgradeBoiler(MTItemList previous, MTItemList output, int count) {
        assemble(
            output,
            previous.get(1),
            ItemList.Casing_SolidSteel.get(count),
            ItemList.Casing_Pipe_Steel.get(count),
            ItemList.Casing_Firebox_Steel.get(count),
            part(OrePrefixes.plate, Materials.Steel, count * 2),
            part(OrePrefixes.frameGt, Materials.Steel, count),
            part(OrePrefixes.gearGt, Materials.Steel, count));
    }

    private static void wirelessHatch(MTItemList base, MTItemList output) {
        assemble(
            output,
            base.get(1),
            new ItemStack(Blocks.redstone_block, 4),
            new ItemStack(Blocks.gold_block, 2),
            new ItemStack(Blocks.obsidian, 4),
            part(OrePrefixes.frameGt, Materials.Steel, 2),
            pipe(4));
    }

    private static void assemble(MTItemList controller, ItemStack... inputs) {
        GTValues.RA.stdBuilder()
            .itemInputs(inputs)
            .itemOutputs(controller.get(1))
            .duration(30 * SECONDS)
            .eut(RECIPE_LV)
            .addTo(assemblerRecipes);
    }

    private static ItemStack gearbox(int count) {
        return ItemList.Casing_Gearbox_Bronze.get(count);
    }

    private static ItemStack firebox(int count) {
        return ItemList.Casing_Firebox_Bronze.get(count);
    }

    private static ItemStack pipe(int count) {
        return ItemList.Casing_Pipe_Bronze.get(count);
    }

    private static ItemStack iron(int count) {
        return new ItemStack(Blocks.iron_block, count);
    }

    private static ItemStack copper(int count) {
        return part(OrePrefixes.plate, Materials.Copper, count);
    }

    private static ItemStack rod(int count) {
        return part(OrePrefixes.stick, Materials.Bronze, count);
    }

    private static ItemStack part(OrePrefixes prefix, Materials material, int amount) {
        return GTOreDictUnificator.get(prefix, material, amount);
    }
}
