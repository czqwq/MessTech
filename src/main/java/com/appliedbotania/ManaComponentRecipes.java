package com.appliedbotania;

import static gregtech.api.recipe.RecipeMaps.circuitAssemblerRecipes;
import static gregtech.api.util.GTRecipeBuilder.HALF_INGOTS;
import static gregtech.api.util.GTRecipeBuilder.SECONDS;

import net.minecraft.item.ItemStack;

import com.dreammaster.item.NHItemList;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.enums.TierEU;
import gregtech.api.objects.SubstituteFluidStack;
import gregtech.api.util.GTOreDictUnificator;
import vazkii.botania.common.item.ModItems;

/** NHCoreMod's ME component progression, with mana powder and a separate circuit setting. */
final class ManaComponentRecipes {

    private ManaComponentRecipes() {}

    static void register() {
        var gold = NHItemList.LogicProcessorItemGoldCore;
        var diamond = NHItemList.EngineeringProcessorItemDiamondCore;
        var emerald = NHItemList.EngineeringProcessorItemEmeraldCore;
        var advanced = NHItemList.EngineeringProcessorItemAdvEmeraldCore;

        // NHCoreMod CircuitAssemblerRecipes (1k through 64k).
        add(
            0,
            Materials.ULV,
            NHItemList.ChargedCertusQuartzDust.get(2),
            gold,
            ItemList.Circuit_Board_Basic.get(1),
            TierEU.RECIPE_LV);
        add(
            1,
            Materials.LV,
            circuits(Materials.ULV, 16),
            gold,
            ItemList.Circuit_Board_Coated_Basic.get(1),
            TierEU.RECIPE_LV);
        add(
            2,
            Materials.MV,
            circuits(Materials.LV, 16),
            diamond,
            ItemList.Circuit_Board_Phenolic_Good.get(1),
            TierEU.RECIPE_MV);
        add(
            3,
            Materials.HV,
            circuits(Materials.MV, 16),
            diamond,
            ItemList.Circuit_Board_Epoxy_Advanced.get(1),
            TierEU.RECIPE_HV);

        // NHCoreMod ScriptAppliedEnergistics2 (256k through 16M). The 16M recipe deliberately skips ZPM.
        add(
            4,
            Materials.EV,
            circuits(Materials.HV, 16),
            emerald,
            ItemList.Circuit_Board_Fiberglass_Advanced.get(1),
            TierEU.RECIPE_EV);
        add(
            5,
            Materials.IV,
            circuits(Materials.EV, 16),
            emerald,
            ItemList.Circuit_Board_Multifiberglass_Elite.get(1),
            TierEU.RECIPE_IV);
        add(
            6,
            Materials.LuV,
            circuits(Materials.IV, 16),
            advanced,
            ItemList.Circuit_Board_Wetware_Extreme.get(1),
            TierEU.RECIPE_LuV);
        add(
            7,
            Materials.UV,
            circuits(Materials.LuV, 16),
            advanced,
            ItemList.Circuit_Board_Bio_Ultra.get(1),
            TierEU.RECIPE_UV);

        // Applied Botania extends the progression to 64M, 256M and 1G using craftable optical boards.
        add(
            8,
            Materials.UHV,
            circuits(Materials.UV, 16),
            advanced,
            ItemList.Circuit_Board_Optical.get(1),
            TierEU.RECIPE_UHV);
        add(
            9,
            Materials.UEV,
            circuits(Materials.UHV, 16),
            advanced,
            ItemList.Circuit_Board_Optical.get(2),
            TierEU.RECIPE_UEV);
        add(
            10,
            Materials.UIV,
            circuits(Materials.UEV, 16),
            advanced,
            ItemList.Circuit_Board_Optical.get(4),
            TierEU.RECIPE_UIV);
    }

    private static ItemStack circuits(Materials tier, int count) {
        return GTOreDictUnificator.get(OrePrefixes.circuit, tier, count);
    }

    private static void add(int index, Materials tier, ItemStack secondary, NHItemList processor, ItemStack board,
        long eut) {
        // Setting 1 already matches the four non-mana inputs of the corresponding ME item component.
        var recipe = GTValues.RA.stdBuilder()
            .itemInputs(
                circuits(tier, index == 0 ? 2 : 4),
                secondary,
                processor.get(),
                board,
                new ItemStack(ModItems.manaResource, 4, 23))
            .circuit(2)
            .itemOutputs(new ItemStack(BotaniaApplie.components[index]))
            .fluidInputs(SubstituteFluidStack.soldering(HALF_INGOTS))
            .duration(10 * SECONDS)
            .eut(eut);
        if (index != 0) recipe.requiresCleanRoom();
        recipe.addTo(circuitAssemblerRecipes);
    }
}
