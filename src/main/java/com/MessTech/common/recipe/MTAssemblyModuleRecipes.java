package com.MessTech.common.recipe;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import com.MessTech.common.items.MTItemList;
import com.MessTech.common.items.MTItems;

import appeng.api.AEApi;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.enums.TierEU;
import gregtech.api.util.GTOreDictUnificator;
import gtPlusPlus.core.material.MaterialMisc;
import tectech.recipe.TTRecipeAdder;
import tectech.thing.CustomItemList;

/** Research-station assembly-line progression for AIC; the debug module remains creative-only. */
public final class MTAssemblyModuleRecipes {

    private MTAssemblyModuleRecipes() {}

    public static void load() {
        industrial(
            ItemList.BeamCrafter.get(1),
            MTItemList.MTAICParticleCaptureModule.get(1),
            ItemList.Field_Generator_UIV.get(8),
            ItemList.Emitter_UIV.get(8));
        industrial(
            ItemList.Machine_IV_Bender.get(1),
            MTItemList.MTAICPrecisionFormingModule.get(1),
            ItemList.Robot_Arm_UIV.get(8),
            ItemList.Electric_Motor_UIV.get(8));
        industrial(
            ItemList.Machine_Multi_LargeChemicalReactor.get(1),
            MTItemList.MTAICContinuousChemicalModule.get(1),
            ItemList.Electric_Pump_UIV.get(16),
            ItemList.Field_Generator_UIV.get(4));
        industrial(
            ItemList.Machine_IV_Centrifuge.get(1),
            MTItemList.MTAICPhaseSeparationModule.get(1),
            ItemList.Electric_Motor_UIV.get(8),
            ItemList.Sensor_UIV.get(8));
        research(
            ItemList.Sensor_UIV.get(1),
            MTItems.processingModule.blankStack(),
            new Object[] { ItemList.Hull_UIV.get(1), circuit(Materials.UIV, 2), ItemList.Sensor_UIV.get(2),
                ItemList.Emitter_UIV.get(2), part(OrePrefixes.plate, Materials.Infinity, 8),
                part(OrePrefixes.wireGt04, Materials.SuperconductorUIV, 4) },
            TierEU.RECIPE_UIV,
            8_388_608,
            8192,
            60,
            2304);

        research(
            MTItems.processingModule.blankStack(),
            MTItemList.MTProcessingModuleHatch.get(1),
            new Object[] { ItemList.Hull_UIV.get(1), ItemList.Automation_ChestBuffer_UIV.get(1),
                MTItems.processingModule.blankStack(), MTItems.processingModule.blankStack(),
                MTItems.processingModule.blankStack(), MTItems.processingModule.blankStack(), circuit(Materials.UIV, 4),
                ItemList.Robot_Arm_UIV.get(4), ItemList.Field_Generator_UIV.get(2),
                part(OrePrefixes.plate, Materials.Infinity, 16) },
            TierEU.RECIPE_UIV,
            16_777_216,
            8192,
            120,
            4608);

        ItemStack aeInterface = AEApi.instance()
            .definitions()
            .blocks()
            .iface()
            .maybeStack(1)
            .get();
        research(
            aeInterface,
            MTItemList.MTAssemblyUplinkHatch.get(1),
            new Object[] { ItemList.Hull_UIV.get(1), AEApi.instance()
                .definitions()
                .blocks()
                .iface()
                .maybeStack(16)
                .get(), circuit(Materials.UIV, 8), ItemList.Emitter_UIV.get(4), ItemList.Sensor_UIV.get(4),
                ItemList.Field_Generator_UIV.get(2), part(OrePrefixes.wireGt16, Materials.SuperconductorUIV, 8) },
            TierEU.RECIPE_UIV,
            16_777_216,
            8192,
            120,
            4608);

        research(
            ItemList.Machine_Multi_Assemblyline.get(1),
            MTItemList.MTAICAssemblyModule.get(1),
            new Object[] { ItemList.Hull_UMV.get(4), ItemList.Machine_Multi_Assemblyline.get(4),
                MTItemList.MTProcessingModuleHatch.get(4), MTItemList.MTAssemblyUplinkHatch.get(4),
                circuit(Materials.UMV, 16), ItemList.Robot_Arm_UMV.get(16), ItemList.Field_Generator_UMV.get(8),
                CustomItemList.Godforge_BoundlessStructureCasing.get(16),
                part(OrePrefixes.frameGt, Materials.SpaceTime, 8) },
            TierEU.RECIPE_UMV,
            33_554_432,
            16384,
            300,
            18432);

        research(
            CustomItemList.Machine_Multi_PlasmaModule.get(1),
            MTItemList.MTAICPlasmaModule.get(1),
            new Object[] { CustomItemList.Machine_Multi_PlasmaModule.get(1), ItemList.Hull_UMV.get(4),
                circuit(Materials.UMV, 16), ItemList.Field_Generator_UMV.get(16), ItemList.Electric_Pump_UMV.get(16),
                CustomItemList.Godforge_GravitonFlowModulatorTier2.get(4),
                CustomItemList.Godforge_StellarEnergySiphonCasing.get(16),
                part(OrePrefixes.wireGt16, Materials.SuperconductorUMV, 16),
                part(OrePrefixes.frameGt, Materials.SpaceTime, 8) },
            TierEU.RECIPE_UMV,
            33_554_432,
            16384,
            300,
            18432);

        research(
            CustomItemList.Machine_Multi_QuarkGluonPlasmaModule.get(1),
            MTItemList.MTAICExoticModule.get(1),
            new Object[] { CustomItemList.Machine_Multi_QuarkGluonPlasmaModule.get(1),
                MTItemList.MTAICPlasmaModule.get(1), ItemList.Hull_UXV.get(4), circuit(Materials.UXV, 16),
                ItemList.Field_Generator_UXV.get(16), ItemList.Electric_Pump_UXV.get(16),
                CustomItemList.Godforge_GravitonFlowModulatorTier3.get(4),
                CustomItemList.Godforge_SingularityShieldingCasing.get(16),
                part(OrePrefixes.frameGt, Materials.SpaceTime, 16) },
            TierEU.RECIPE_UXV,
            67_108_864,
            32768,
            600,
            36864);

        // UIV entry point: pay in component quantity rather than higher-tier controllers or ring casings.
        TTRecipeAdder.addResearchableAssemblylineRecipe(
            ItemList.Field_Generator_UIV.get(1),
            33_554_432,
            16384,
            (int) TierEU.RECIPE_UIV,
            1,
            new Object[] { ItemList.Hull_UIV.get(8), circuit(Materials.UIV, 32), ItemList.Field_Generator_UIV.get(16),
                ItemList.Robot_Arm_UIV.get(16), ItemList.Sensor_UIV.get(8), ItemList.Emitter_UIV.get(8),
                part(OrePrefixes.frameGt, Materials.Infinity, 16), part(OrePrefixes.plateDense, Materials.Infinity, 16),
                part(OrePrefixes.wireGt16, Materials.SuperconductorUIV, 16) },
            new FluidStack[] { MaterialMisc.MUTATED_LIVING_SOLDER.getFluidStack(18432),
                Materials.Infinity.getMolten(9216), Materials.Lubricant.getFluid(64000) },
            MTItemList.MTAIC.get(1),
            300 * 20,
            (int) TierEU.RECIPE_UIV);
    }

    private static void industrial(ItemStack controller, ItemStack output, ItemStack firstPart, ItemStack secondPart) {
        ItemStack controllers = controller.copy();
        controllers.stackSize = 4;
        TTRecipeAdder.addResearchableAssemblylineRecipe(
            controller,
            16_777_216,
            8192,
            (int) TierEU.RECIPE_UIV,
            1,
            new Object[] { controllers, ItemList.Hull_UIV.get(4), circuit(Materials.UIV, 16), firstPart, secondPart,
                part(OrePrefixes.frameGt, Materials.Infinity, 8), part(OrePrefixes.plateDense, Materials.Infinity, 8),
                part(OrePrefixes.wireGt16, Materials.SuperconductorUIV, 8) },
            new FluidStack[] { MaterialMisc.MUTATED_LIVING_SOLDER.getFluidStack(9216),
                Materials.Infinity.getMolten(9216), Materials.Lubricant.getFluid(64000) },
            output,
            180 * 20,
            (int) TierEU.RECIPE_UIV);
    }

    private static Object[] circuit(Materials tier, int count) {
        return new Object[] { OrePrefixes.circuit.get(tier), count };
    }

    private static ItemStack part(OrePrefixes prefix, Materials material, int count) {
        return GTOreDictUnificator.get(prefix, material, count);
    }

    private static void research(ItemStack researchItem, ItemStack output, Object[] inputs, long eut, int computation,
        int computationPerSecond, int seconds, int solder) {
        TTRecipeAdder.addResearchableAssemblylineRecipe(
            researchItem,
            computation,
            computationPerSecond,
            (int) eut,
            1,
            inputs,
            new FluidStack[] { MaterialMisc.MUTATED_LIVING_SOLDER.getFluidStack(solder),
                Materials.Infinity.getMolten(solder), Materials.SpaceTime.getMolten(solder / 2) },
            output,
            seconds * 20,
            (int) eut);
    }
}
