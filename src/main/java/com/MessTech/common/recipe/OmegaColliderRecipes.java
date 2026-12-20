package com.MessTech.common.recipe;

import static gregtech.api.enums.TierEU.RECIPE_UEV;
import static gregtech.api.enums.TierEU.RECIPE_UIV;
import static gregtech.api.util.GTRecipeBuilder.HOURS;
import static gregtech.api.util.GTRecipeBuilder.MINUTES;
import static gregtech.api.util.GTRecipeBuilder.STACKS;

import net.minecraftforge.fluids.FluidStack;

import com.MessTech.common.items.MTItemList;

import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.util.GTOreDictUnificator;
import gtPlusPlus.core.material.MaterialMisc;
import tectech.recipe.TTRecipeAdder;

/** Research station and 16-bus assembly line recipes for the two collider tiers. */
public final class OmegaColliderRecipes {

    private OmegaColliderRecipes() {}

    public static void register() {
        // One cell per run. GT5U's LHCb casing requires UIV Beam Craft, so the UEV stages use the
        // first three detectors and the UEV superconducting solenoid used by the gravity module.
        // Keep research and assembly voltages equal. GT5U 264 writes the research EU/t to the data stick.
        TTRecipeAdder.addResearchableAssemblylineRecipe(
            ItemList.LargeHadronCollider.get(1),
            2_097_152,
            1024,
            (int) RECIPE_UEV,
            16,
            new Object[] { ItemList.LargeHadronCollider.get(4), ItemList.BeamCrafter.get(16),
                ItemList.BeamSplitter.get(16), ItemList.BeamStabilizer.get(16), ItemList.CMSCasing.get(64),
                ItemList.ATLASCasing.get(64), ItemList.ALICECasing.get(64),
                ItemList.Superconducting_Magnet_Solenoid_UEV.get(64), ItemList.Field_Generator_UEV.get(32),
                ItemList.Sensor_UEV.get(64), ItemList.Emitter_UEV.get(64), ItemList.UEV_Coil.get(64),
                ItemList.AdvancedBeamlineOutputHatch.get(64),
                new Object[] { OrePrefixes.circuit.get(Materials.UEV), 64 },
                GTOreDictUnificator.get(OrePrefixes.plateDense, Materials.Infinity, 64),
                GTOreDictUnificator.get(OrePrefixes.wireGt16, Materials.SuperconductorUEV, 64) },
            colliderFluids(64, 1_024_000),
            MTItemList.MTOmegaCollisionCell.get(1),
            15 * MINUTES,
            (int) RECIPE_UEV);

        // Each item fits one bus slot. Even the largest fluid fits a single UHV input hatch.
        TTRecipeAdder.addResearchableAssemblylineRecipe(
            MTItemList.MTOmegaCollisionCell.get(1),
            16_777_216,
            4096,
            (int) RECIPE_UEV,
            16,
            new Object[] { MTItemList.MTOmegaCollisionCell.get(64), ItemList.LargeHadronCollider.get(64),
                ItemList.BeamCrafter.get(64), ItemList.BeamSplitter.get(64), ItemList.BeamStabilizer.get(64),
                MTItemList.MTWirelessBeamlineAdvancedOutput.get(64), MTItemList.MTWirelessBeamlineInput.get(64),
                ItemList.Field_Generator_UEV.get(64), ItemList.Robot_Arm_UEV.get(64),
                ItemList.Electric_Pump_UEV.get(64), ItemList.Conveyor_Module_UEV.get(64),
                ItemList.Superconducting_Magnet_Solenoid_UEV.get(64), ItemList.UEV_Coil.get(64),
                new Object[] { OrePrefixes.circuit.get(Materials.UEV), 64 },
                GTOreDictUnificator.get(OrePrefixes.plateDense, Materials.Infinity, 64),
                GTOreDictUnificator.get(OrePrefixes.wireGt16, Materials.SuperconductorUEV, 64) },
            colliderFluids(384, 4_096_000),
            MTItemList.MTOmegaHadronCollider.get(1),
            HOURS,
            (int) RECIPE_UEV);

        // Research a spare filtered transmitter so fitting the upgrade never requires dismantling the collider.
        TTRecipeAdder.addResearchableAssemblylineRecipe(
            MTItemList.MTWirelessBeamlineAdvancedOutput.get(1),
            33_554_432,
            8192,
            (int) RECIPE_UIV,
            16,
            new Object[] { MTItemList.MTOmegaCollisionCell.get(32), ItemList.LHCbCasing.get(64),
                MTItemList.MTWirelessBeamlineAdvancedOutput.get(64), MTItemList.MTWirelessBeamlineInput.get(64),
                ItemList.BeamMirror.get(64), ItemList.BeamSplitter.get(64), ItemList.BeamStabilizer.get(64),
                ItemList.Robot_Arm_UIV.get(64), ItemList.Electric_Pump_UIV.get(64),
                ItemList.Conveyor_Module_UIV.get(64), ItemList.Sensor_UIV.get(64), ItemList.Emitter_UIV.get(64),
                ItemList.UIV_Coil.get(64), ItemList.Superconducting_Magnet_Solenoid_UIV.get(64),
                new Object[] { OrePrefixes.circuit.get(Materials.UIV), 64 },
                GTOreDictUnificator.get(OrePrefixes.wireGt16, Materials.SuperconductorUIV, 64) },
            new FluidStack[] { MaterialMisc.MUTATED_LIVING_SOLDER.getFluidStack(768 * STACKS),
                Materials.TranscendentMetal.getMolten(768 * STACKS),
                Materials.DimensionallyShiftedSuperfluid.getFluid(8_000_000),
                Materials.SuperCoolant.getFluid(8_192_000) },
            MTItemList.MTOmegaAutoReturnUpgrade.get(1),
            2 * HOURS,
            (int) RECIPE_UIV);
    }

    private static FluidStack[] colliderFluids(int ingotStacks, int coolant) {
        int amount = ingotStacks * STACKS;
        return new FluidStack[] { MaterialMisc.MUTATED_LIVING_SOLDER.getFluidStack(amount),
            Materials.Infinity.getMolten(amount), Materials.CosmicNeutronium.getMolten(amount),
            Materials.SuperCoolant.getFluid(coolant) };
    }
}
