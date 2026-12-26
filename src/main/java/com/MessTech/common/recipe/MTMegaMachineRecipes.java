package com.MessTech.common.recipe;

import static gregtech.api.enums.TierEU.RECIPE_UHV;
import static gregtech.api.recipe.RecipeMaps.assemblerRecipes;
import static gregtech.api.util.GTRecipeBuilder.INGOTS;
import static gregtech.api.util.GTRecipeBuilder.MINUTES;

import net.minecraft.item.ItemStack;

import com.MessTech.common.items.MTItemList;
import com.MessTech.common.machine.mega.MegaSeedBreeding;
import com.gtnewhorizon.cropsnh.api.CropsNHItemList;

import bartworks.common.loaders.ItemRegistry;
import gregtech.api.casing.Casings;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Mods;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTUtility;

/** Controller upgrades use the original machines and GT components. TST is only a balance reference. */
final class MTMegaMachineRecipes {

    private MTMegaMachineRecipes() {}

    static void load() {
        if (Mods.CropsNH.isModLoaded()) MegaSeedBreeding.registerNEIRecipes();
        ItemStack farms = Mods.CropsNH.isModLoaded() ? CropsNHItemList.IndustrialFarmController.get(8)
            : Casings.SterileFarmCasing.toStack(64);
        assemble(
            MTItemList.MTFTLCultivationCenter,
            20,
            ItemList.TreeGrowSimulator.get(8),
            farms,
            ItemList.Electric_Pump_UHV.get(16),
            ItemList.Field_Generator_UHV.get(8),
            Casings.ElectrumFluxCoilBlock.toStack(32));

        if (MTItemList.MTChaosEvolutionChamber.hasBeenSet()
            && kubatech.api.enums.ItemList.ExtremeEntityCrusher.hasBeenSet()) {
            assemble(
                MTItemList.MTChaosEvolutionChamber,
                21,
                kubatech.api.enums.ItemList.ExtremeEntityCrusher.get(16),
                ItemList.Sensor_UHV.get(16),
                ItemList.Emitter_UHV.get(16),
                ItemList.Field_Generator_UHV.get(8),
                Casings.ContainmentFieldMachineCasing.toStack(32));
        }

        assemble(
            MTItemList.MTLargeCircuitAssemblyChamber,
            22,
            GTUtility.copyAmount(16, ItemRegistry.cal),
            ItemList.Machine_UV_CircuitAssembler.get(16),
            ItemList.Robot_Arm_UHV.get(32),
            ItemList.Emitter_UHV.get(8),
            Casings.ProcessorMachineCasing.toStack(32));
    }

    private static void assemble(MTItemList result, int circuit, ItemStack base, ItemStack second, ItemStack third,
        ItemStack fourth, ItemStack casing) {
        GTValues.RA.stdBuilder()
            .itemInputs(
                base,
                second,
                third,
                fourth,
                casing,
                GTOreDictUnificator.get(OrePrefixes.circuit, Materials.UHV, 16))
            .circuit(circuit)
            .fluidInputs(Materials.SolderingAlloy.getMolten(128 * INGOTS))
            .itemOutputs(result.get(1))
            .eut(RECIPE_UHV)
            .duration(16 * MINUTES)
            .addTo(assemblerRecipes);
    }
}
