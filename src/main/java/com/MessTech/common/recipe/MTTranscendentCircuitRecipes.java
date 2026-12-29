package com.MessTech.common.recipe;

import static com.MessTech.common.items.MTTranscendentComponent.MTPhaseWafer;
import static com.MessTech.common.items.MTTranscendentComponent.MTTranscendentAssembly;
import static com.MessTech.common.items.MTTranscendentComponent.MTTranscendentBoard;
import static com.MessTech.common.items.MTTranscendentComponent.MTTranscendentComputer;
import static com.MessTech.common.items.MTTranscendentComponent.MTTranscendentCore;
import static com.MessTech.common.items.MTTranscendentComponent.MTTranscendentFrame;
import static com.MessTech.common.items.MTTranscendentComponent.MTTranscendentMainframe;
import static com.MessTech.common.items.MTTranscendentComponent.MTTranscendentProcessor;
import static com.MessTech.common.items.MTTranscendentComponent.MTUnsyncedCore;
import static gregtech.api.util.GTRecipeBuilder.SECONDS;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import com.MessTech.common.items.MTTranscendentComponent;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Mods;
import gregtech.api.enums.TierEU;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.metadata.NanochipAssemblyMatrixTierKey;
import gregtech.api.util.GTRecipeConstants;
import gregtech.common.tileentities.machines.multi.nanochip.util.CircuitCalibration;
import gregtech.common.tileentities.machines.multi.nanochip.util.CircuitComponent;
import gtPlusPlus.core.material.MaterialMisc;

/** Native NAC packets throughout. CoreMod registers the conversions by iterating CircuitComponent.VALUES. */
final class MTTranscendentCircuitRecipes {

    private MTTranscendentCircuitRecipes() {}

    static void register() {
        // CoreMod supplies both the source circuits and the NAC input conversions.
        if (!Mods.NewHorizonsCoreMod.isModLoaded()) return;

        GTValues.RA.stdBuilder()
            .itemInputs(
                CircuitComponent.OpticalMainframe.getFakeStack(1),
                CircuitComponent.ProcessedChipASOC.getFakeStack(8))
            .itemOutputs(MTPhaseWafer.packet(8))
            .duration(20 * SECONDS)
            .eut(TierEU.RECIPE_UIV)
            .addTo(RecipeMaps.nanochipEtchingArray);

        GTValues.RA.stdBuilder()
            .itemInputs(MTPhaseWafer.packet(1))
            .fluidInputs(Materials.Lubricant.getFluid(100))
            .itemOutputs(MTUnsyncedCore.packet(8))
            .duration(2 * SECONDS)
            .eut(TierEU.RECIPE_UEV)
            .addTo(RecipeMaps.nanochipCuttingChamber);

        GTValues.RA.stdBuilder()
            .itemInputs(MTUnsyncedCore.packet(1))
            .itemOutputs(MTTranscendentCore.packet(1))
            .duration(2 * SECONDS)
            .eut(TierEU.RECIPE_UEV)
            .addTo(RecipeMaps.nanochipOpticalOrganizer);

        GTValues.RA.stdBuilder()
            .itemInputs(
                CircuitComponent.ProcessedBoardOptical.getFakeStack(1),
                CircuitComponent.ProcessedOpticalSMDResistor.getFakeStack(4),
                CircuitComponent.ProcessedOpticalSMDCapacitor.getFakeStack(4),
                CircuitComponent.ProcessedOpticalSMDInductor.getFakeStack(4),
                CircuitComponent.ProcessedOpticalSMDDiode.getFakeStack(4),
                CircuitComponent.ProcessedOpticalSMDTransistor.getFakeStack(4))
            .fluidInputs(
                Materials.TranscendentMetal.getMolten(144),
                Materials.DimensionallyShiftedSuperfluid.getFluid(250))
            .itemOutputs(MTTranscendentBoard.packet(8))
            .duration(12 * SECONDS)
            .eut(TierEU.RECIPE_UIV)
            .addTo(RecipeMaps.nanochipPartProcessorRecipes);

        GTValues.RA.stdBuilder()
            .itemInputs(
                CircuitComponent.ProcessedBoltTranscendentMetal.getFakeStack(4),
                CircuitComponent.ProcessedWireInfinity.getFakeStack(2),
                CircuitComponent.ProcessedSuperconductorUEV.getFakeStack(2))
            .itemOutputs(MTTranscendentFrame.packet(8))
            .duration(8 * SECONDS)
            .eut(TierEU.RECIPE_UEV)
            .addTo(RecipeMaps.nanochipEncasementWrapper);

        matrix(
            MTTranscendentProcessor.packet(16),
            VoltageIndex.UIV,
            TierEU.RECIPE_UIV,
            32,
            parts(16),
            MaterialMisc.MUTATED_LIVING_SOLDER.getFluidStack(576),
            Materials.SuperCoolant.getFluid(1000));
        matrix(
            MTTranscendentAssembly.packet(8),
            VoltageIndex.UIV,
            TierEU.RECIPE_UIV,
            64,
            upgrade(8, MTTranscendentProcessor, 16, CircuitComponent.PicoCircuit),
            MaterialMisc.MUTATED_LIVING_SOLDER.getFluidStack(1152),
            Materials.DimensionallyShiftedSuperfluid.getFluid(1000));
        matrix(
            MTTranscendentComputer.packet(4),
            VoltageIndex.UMV,
            TierEU.RECIPE_UMV,
            96,
            upgrade(16, MTTranscendentAssembly, 8, CircuitComponent.QuantumCircuit),
            MaterialMisc.MUTATED_LIVING_SOLDER.getFluidStack(2304),
            Materials.SpaceTime.getMolten(288),
            Materials.ExcitedDTEC.getFluid(1000));
        matrix(
            MTTranscendentMainframe.packet(2),
            VoltageIndex.UXV,
            TierEU.RECIPE_UXV,
            160,
            upgrade(24, MTTranscendentComputer, 4, CircuitComponent.PlanckCircuit),
            Materials.BoundlessCosmicSolder.getFluid(1152),
            Materials.PrimordialMatter.getFluid(1000),
            Materials.PhononMedium.getFluid(1000));
    }

    private static ItemStack[] parts(int sets) {
        return new ItemStack[] { MTTranscendentCore.packet(sets), MTTranscendentBoard.packet(sets),
            MTTranscendentFrame.packet(sets) };
    }

    private static ItemStack[] upgrade(int sets, MTTranscendentComponent previous, int count, CircuitComponent master) {
        // The first item controls VCO routing. The master must be an exact packet, never a tier ore dictionary entry.
        return new ItemStack[] { previous.packet(count), master.getFakeStack(1), MTTranscendentCore.packet(sets),
            MTTranscendentBoard.packet(sets), MTTranscendentFrame.packet(sets) };
    }

    private static void matrix(ItemStack output, int casingTier, long eut, int seconds, ItemStack[] inputs,
        FluidStack... fluids) {
        GTValues.RA.stdBuilder()
            .metadata(NanochipAssemblyMatrixTierKey.INSTANCE, casingTier)
            .metadata(GTRecipeConstants.CIRCUIT_CALIBRATION_TYPE, CircuitCalibration.NONE)
            .itemInputs(inputs)
            .fluidInputs(fluids)
            .itemOutputs(output)
            .duration(seconds * SECONDS)
            .eut(eut)
            .addTo(RecipeMaps.nanochipAssemblyMatrixRecipes);
    }
}
