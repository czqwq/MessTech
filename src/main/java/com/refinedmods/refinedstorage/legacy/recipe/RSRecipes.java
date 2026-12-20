package com.refinedmods.refinedstorage.legacy.recipe;

import static com.refinedmods.refinedstorage.legacy.RSContent.stack;
import static com.refinedmods.refinedstorage.legacy.RefinedStorage.LOG;
import static gregtech.api.enums.TierEU.RECIPE_EV;
import static gregtech.api.enums.TierEU.RECIPE_HV;
import static gregtech.api.enums.TierEU.RECIPE_LV;
import static gregtech.api.enums.TierEU.RECIPE_MV;
import static gregtech.api.recipe.RecipeMaps.assemblerRecipes;
import static gregtech.api.recipe.RecipeMaps.circuitAssemblerRecipes;
import static gregtech.api.util.GTRecipeBuilder.HALF_INGOTS;
import static gregtech.api.util.GTRecipeBuilder.SECONDS;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

import com.dreammaster.item.NHItemList;

import cpw.mods.fml.common.registry.GameRegistry;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.objects.SubstituteFluidStack;
import gregtech.api.util.GTOreDictUnificator;

/** GTNH progression. Only loaded by the RS entry point after GregTech and New Horizons Core. */
public final class RSRecipes {

    // Avoid Railcraft's two-plate tank wall recipes (20) which also match larger titanium assemblies.
    private static final int ASSEMBLY = 15;
    // NHCore's ME and AE2FC components use 1, Applied Botania uses 2.
    private static final int ITEM_PART = 3;
    private static final int FLUID_PART = 4;

    private RSRecipes() {}

    public static void register() {
        components();
        storage();
        network();
        automation();
        terminals();
        wireless();
        security();
        upgrades();
        WorkbenchRecipes.register();
    }

    private static void components() {
        assemble(
            "quartz_enriched_iron",
            4,
            RECIPE_LV,
            5,
            Materials.Iron.getIngots(3),
            Materials.CertusQuartz.getDust(1));
        assemble(
            "quartz_enriched_copper",
            4,
            RECIPE_LV,
            5,
            Materials.Copper.getIngots(3),
            Materials.CertusQuartz.getDust(1));
        assemble("silicon", 8, RECIPE_LV, 5, ItemList.Circuit_Silicon_Wafer.get(1), Materials.CertusQuartz.getDust(2));
        assemble("processor_binding", 8, RECIPE_LV, 5, new ItemStack(Items.string, 2), Materials.Rubber.getPlates(1));

        processor("basic", Materials.Iron, Materials.LV, RECIPE_LV);
        processor("improved", Materials.Gold, Materials.MV, RECIPE_MV);
        processor("advanced", Materials.Diamond, Materials.HV, RECIPE_HV);

        // Same split as NHCore's formation and annihilation cores.
        assemble(
            "construction_core",
            2,
            RECIPE_HV,
            5,
            stack("basic_processor", 4),
            rods(Materials.CertusQuartz, 4),
            Materials.Fluix.getGems(1));
        assemble(
            "destruction_core",
            2,
            RECIPE_HV,
            5,
            stack("basic_processor", 4),
            rods(Materials.NetherQuartz, 4),
            Materials.Fluix.getGems(1));
        assemble(
            "machine_casing",
            1,
            RECIPE_MV,
            5,
            stack("quartz_enriched_iron", 4),
            Materials.StainlessSteel.getPlates(4),
            circuits(Materials.MV, 2));
        assemble(
            "cable",
            6,
            RECIPE_MV,
            5,
            stack("quartz_enriched_copper", 3),
            rods(Materials.CertusQuartz, 4),
            new ItemStack(Blocks.glass, 2),
            Materials.Fluix.getDust(2));
        assemble(
            "wrench",
            1,
            RECIPE_LV,
            5,
            stack("quartz_enriched_iron", 6),
            one("basic_processor"),
            screws(Materials.Steel, 2));
    }

    private static void processor(String grade, Materials metal, Materials tier, long eut) {
        String finished = grade + "_processor";
        String raw = "raw_" + finished;
        solder(
            raw,
            ASSEMBLY,
            eut,
            false,
            one("processor_binding"),
            one("silicon"),
            metal.getPlates(1),
            Materials.RedAlloy.getPlates(1),
            circuits(tier, 1));
        GameRegistry.addSmelting(one(raw), one(finished), 0.0F);
    }

    private static void storage() {
        // The full glass block differentiates this from NHCore's pane-based ME housing.
        assemble(
            "storage_housing",
            1,
            RECIPE_LV,
            5,
            one("quartz_enriched_iron"),
            new ItemStack(Blocks.glass),
            Materials.CertusQuartz.getPlates(1),
            Materials.StainlessSteel.getPlates(2),
            Materials.Aluminium.getPlates(1));

        // NHCore CircuitAssemblerRecipes and ScriptAE2FC, paired in ascending RS capacity order.
        StorageTier first = new StorageTier("1k", "64b", Materials.ULV, ItemList.Circuit_Board_Basic, RECIPE_LV);
        StorageTier second = new StorageTier(
            "4k",
            "256b",
            Materials.LV,
            ItemList.Circuit_Board_Coated_Basic,
            RECIPE_LV);
        StorageTier third = new StorageTier(
            "16k",
            "1024b",
            Materials.MV,
            ItemList.Circuit_Board_Phenolic_Good,
            RECIPE_MV);
        StorageTier fourth = new StorageTier(
            "64k",
            "4096b",
            Materials.HV,
            ItemList.Circuit_Board_Epoxy_Advanced,
            RECIPE_HV);
        first.register(null, NHItemList.LogicProcessorItemGoldCore, ItemList.Electric_Pump_LV.get(1), 1);
        second.register(first, NHItemList.LogicProcessorItemGoldCore, ItemList.Electric_Pump_LV.get(2), 1);
        third.register(second, NHItemList.EngineeringProcessorItemDiamondCore, ItemList.Electric_Pump_MV.get(1), 2);
        fourth.register(third, NHItemList.EngineeringProcessorItemDiamondCore, ItemList.Electric_Pump_MV.get(2), 4);
    }

    private record StorageTier(String item, String fluid, Materials tier, ItemList board, long eut) {

        private void register(StorageTier previous, NHItemList core, ItemStack pump, int fluidCores) {
            ItemStack secondary = previous == null ? NHItemList.ChargedCertusQuartzDust.get(2)
                : circuits(previous.tier, 16);
            parts(core, pump, fluidCores, secondary, secondary);
            if (previous != null) {
                // Reuse loose parts with the same core, board, solder and cleanroom gates as the direct route.
                parts(
                    core,
                    pump,
                    fluidCores,
                    stack(previous.item + "_storage_part", 4),
                    stack(previous.fluid + "_fluid_storage_part", 4));
            }
            WorkbenchRecipes.media(item + "_storage_");
            WorkbenchRecipes.media(fluid + "_fluid_storage_");
        }

        private void parts(NHItemList core, ItemStack pump, int fluidCores, ItemStack itemFeed, ItemStack fluidFeed) {
            boolean first = tier == Materials.ULV;
            int amount = first ? 2 : 4;
            solder(
                item + "_storage_part",
                ITEM_PART,
                eut,
                !first,
                circuits(tier, amount),
                itemFeed,
                board.get(1),
                core.get(),
                one("silicon"));
            solder(
                fluid + "_fluid_storage_part",
                FLUID_PART,
                eut,
                !first,
                circuits(tier, amount),
                fluidFeed,
                board.get(1),
                NHItemList.EngineeringProcessorFluidDiamondCore.get(fluidCores),
                pump);
        }
    }

    private static void network() {
        assemble(
            "controller",
            1,
            RECIPE_HV,
            5,
            one("machine_casing"),
            Materials.Titanium.getPlates(4),
            circuits(Materials.HV, 2),
            stack("advanced_processor", 2),
            Materials.Fluix.getGems(4));
        assemble(
            "disk_drive",
            1,
            RECIPE_HV,
            5,
            one("machine_casing"),
            Materials.Titanium.getPlates(4),
            circuits(Materials.HV, 1),
            one("advanced_processor"),
            stack("cable", 2),
            new ItemStack(Blocks.chest),
            one("storage_housing"));
        // Build from the components of a pair of bays to avoid ever consuming drives containing disks.
        assemble(
            "disk_interface",
            1,
            RECIPE_HV,
            5,
            stack("machine_casing", 2),
            stack("storage_housing", 2),
            Materials.Titanium.getPlates(3),
            stack("cable", 3),
            one("construction_core"),
            one("destruction_core"),
            one("basic_processor"));
        assemble(
            "detector",
            1,
            RECIPE_MV,
            10,
            one("machine_casing"),
            new ItemStack(Items.comparator, 2),
            new ItemStack(Blocks.redstone_torch),
            one("improved_processor"));
        assemble(
            "relay",
            1,
            RECIPE_HV,
            10,
            one("machine_casing"),
            one("cable"),
            one("advanced_processor"),
            new ItemStack(Blocks.redstone_torch),
            ItemList.Electric_Piston_LV.get(1));
    }

    private static void automation() {
        bus("importer", "destruction_core");
        bus("exporter", "construction_core");
        assemble(
            "interface",
            1,
            RECIPE_HV,
            5,
            ItemList.Casing_EV.get(1),
            Materials.Titanium.getPlates(4),
            stack("cable", 2),
            one("construction_core"),
            one("destruction_core"),
            NHItemList.EngineeringProcessorFluidDiamondCore.get(2));
        assemble(
            "external_storage",
            1,
            RECIPE_MV,
            10,
            ItemList.Casing_EV.get(1),
            one("cable"),
            one("construction_core"),
            one("destruction_core"),
            new ItemStack(Blocks.chest),
            ItemList.Electric_Piston_LV.get(1),
            ItemList.Electric_Pump_LV.get(1),
            one("improved_processor"));
        assemble(
            "constructor",
            1,
            RECIPE_MV,
            10,
            one("cable"),
            one("construction_core"),
            one("improved_processor"),
            new ItemStack(Blocks.hopper),
            Materials.Fluix.getGems(3),
            Materials.Diamond.getGems(2));
        assemble(
            "destructor",
            1,
            RECIPE_MV,
            10,
            one("cable"),
            one("destruction_core"),
            one("improved_processor"),
            ItemList.Electric_Motor_LV.get(1),
            Materials.Fluix.getGems(3),
            Materials.Diamond.getGems(2));
        assemble(
            "autocrafter",
            1,
            RECIPE_HV,
            10,
            ItemList.Machine_EV_Assembler.get(1),
            Materials.Titanium.getPlates(4),
            new ItemStack(Blocks.glass, 2),
            one("construction_core"),
            one("destruction_core"),
            stack("advanced_processor", 2),
            one("machine_casing"));
    }

    private static void bus(String id, String core) {
        assemble(
            id,
            1,
            RECIPE_MV,
            10,
            one("cable"),
            one(core),
            one("improved_processor"),
            Materials.Titanium.getPlates(1),
            screws(Materials.CertusQuartz, 2),
            Materials.NetherQuartz.getPlates(2),
            ItemList.Electric_Piston_LV.get(1),
            ItemList.Electric_Pump_LV.get(1));
    }

    private static void terminals() {
        assemble(
            "storage_monitor",
            1,
            RECIPE_MV,
            10,
            one("machine_casing"),
            ItemList.Cover_Screen.get(1),
            one("cable"),
            one("basic_processor"),
            new ItemStack(Blocks.redstone_torch),
            screws(Materials.CertusQuartz, 2),
            Materials.NetherQuartz.getPlates(3));
        assemble(
            "grid",
            1,
            RECIPE_MV,
            20,
            one("machine_casing"),
            ItemList.Cover_Screen.get(1),
            one("cable"),
            Materials.Titanium.getPlates(1),
            Materials.CertusQuartz.getPlates(1),
            stack("improved_processor", 2),
            one("construction_core"),
            one("destruction_core"));
        assemble(
            "pattern",
            1,
            RECIPE_MV,
            5,
            stack("quartz_enriched_iron", 3),
            new ItemStack(Blocks.glass, 3),
            Materials.RedAlloy.getPlates(1),
            one("silicon"));
        assemble(
            "portable_grid",
            1,
            RECIPE_MV,
            10,
            one("machine_casing"),
            ItemList.Cover_Screen.get(2),
            one("1k_storage_part"),
            ItemList.Battery_Buffer_4by4_HV.get(1),
            one("advanced_processor"),
            stack("cable", 2),
            screws(Materials.Titanium, 2));
        assemble(
            "autocrafter_manager",
            1,
            RECIPE_HV,
            10,
            one("machine_casing"),
            ItemList.Cover_Screen.get(1),
            stack("advanced_processor", 2),
            ItemList.Robot_Arm_EV.get(1),
            stack("cable", 2),
            circuits(Materials.EV, 1));
        assemble(
            "autocrafting_monitor",
            1,
            RECIPE_MV,
            10,
            one("machine_casing"),
            ItemList.Cover_Screen.get(1),
            stack("improved_processor", 2),
            new ItemStack(Items.clock),
            screws(Materials.CertusQuartz, 2),
            Materials.NetherQuartz.getPlates(2));
    }

    private static void wireless() {
        assemble(
            "wireless_transmitter",
            1,
            RECIPE_HV,
            3,
            one("cable"),
            one("improved_processor"),
            ItemList.Emitter_HV.get(1),
            screws(Materials.Titanium, 2),
            Materials.Fluix.getGems(2),
            new ItemStack(Items.ender_eye));
        // Mirror the master circuits and EV buffer in NHCore's dense energy cell without consuming charged devices.
        handheld("wireless_grid", one("construction_core"));
        handheld("wireless_autocrafting_monitor", new ItemStack(Items.clock));
        endpoint("network_receiver", ItemList.Sensor_EV);
        endpoint("network_transmitter", ItemList.Emitter_EV);
    }

    private static void handheld(String id, ItemStack function) {
        assemble(
            id,
            1,
            RECIPE_HV,
            10,
            one("machine_casing"),
            ItemList.Cover_Screen.get(1),
            one("advanced_processor"),
            ItemList.Emitter_EV.get(1),
            ItemList.Sensor_EV.get(1),
            circuits(Materials.LuV, 2),
            ItemList.Battery_Buffer_4by4_EV.get(1),
            function);
    }

    private static void endpoint(String id, ItemList transducer) {
        assemble(
            id,
            1,
            RECIPE_EV,
            10,
            one("machine_casing"),
            Materials.Titanium.getPlates(4),
            new ItemStack(Items.ender_pearl, 4),
            stack("advanced_processor", 2),
            one("construction_core"),
            one("destruction_core"),
            ItemList.Field_Generator_EV.get(1),
            transducer.get(1));
    }

    private static void security() {
        assemble(
            "configuration_card",
            1,
            RECIPE_HV,
            5,
            one("improved_processor"),
            circuits(Materials.EV, 1),
            Materials.Titanium.getPlates(1),
            Materials.Gold.getPlates(2),
            Materials.RedAlloy.getPlates(1));
        assemble(
            "network_card",
            1,
            RECIPE_HV,
            5,
            one("advanced_processor"),
            Materials.Titanium.getPlates(1),
            Materials.Gold.getPlates(2),
            Materials.Fluix.getGems(1),
            ItemList.Emitter_HV.get(1));
        assemble(
            "security_card",
            1,
            RECIPE_HV,
            5,
            one("advanced_processor"),
            Materials.Titanium.getPlates(1),
            Materials.Gold.getPlates(2),
            Materials.RedAlloy.getPlates(1),
            ItemList.Cover_Screen.get(1));
        assemble(
            "security_manager",
            1,
            RECIPE_HV,
            10,
            one("machine_casing"),
            ItemList.Cover_Screen.get(1),
            ItemList.Sensor_EV.get(1),
            stack("advanced_processor", 2),
            Materials.Titanium.getPlates(4),
            Materials.RedAlloy.getPlates(2),
            new ItemStack(Blocks.chest));
    }

    private static void upgrades() {
        assemble(
            "upgrade",
            1,
            RECIPE_HV,
            5,
            stack("quartz_enriched_iron", 2),
            one("improved_processor"),
            Materials.RedAlloy.getPlates(1),
            Materials.Gold.getPlates(2),
            Materials.Aluminium.getPlates(3));
        assemble(
            "speed_upgrade",
            1,
            RECIPE_HV,
            5,
            one("upgrade"),
            Materials.Fluix.getGems(1),
            one("basic_processor"),
            one("advanced_processor"),
            Materials.Platinum.getPlates(2),
            Materials.Titanium.getPlates(3));
        assemble(
            "stack_upgrade",
            1,
            RECIPE_HV,
            5,
            stack("speed_upgrade", 4),
            one("4k_storage_part"),
            ItemList.Conveyor_Module_HV.get(1));
        assemble(
            "regulator_upgrade",
            1,
            RECIPE_HV,
            5,
            one("upgrade"),
            new ItemStack(Items.comparator),
            Materials.RedAlloy.getPlates(2),
            one("improved_processor"));
        assemble(
            "range_upgrade",
            1,
            RECIPE_HV,
            5,
            one("upgrade"),
            Materials.EnderPearl.getPlates(1),
            Materials.Titanium.getPlates(2),
            Materials.Aluminium.getPlates(1),
            Materials.Fluix.getDust(1),
            Materials.CertusQuartz.getGems(1));
        assemble(
            "autocrafting_upgrade",
            1,
            RECIPE_HV,
            5,
            one("upgrade"),
            stack("1k_storage_part", 2),
            new ItemStack(Blocks.crafting_table),
            one("construction_core"));
    }

    private static ItemStack one(String id) {
        return stack(id, 1);
    }

    private static ItemStack screws(Materials material, int count) {
        return GTOreDictUnificator.get(OrePrefixes.screw, material, count);
    }

    private static ItemStack rods(Materials material, int count) {
        return GTOreDictUnificator.get(OrePrefixes.stick, material, count);
    }

    private static ItemStack circuits(Materials tier, int count) {
        return GTOreDictUnificator.get(OrePrefixes.circuit, tier, count);
    }

    private static void assemble(String id, int count, long eut, int seconds, ItemStack... inputs) {
        if (!valid(id, inputs)) return;
        var recipe = GTValues.RA.stdBuilder()
            .itemInputs(inputs)
            .circuit(ASSEMBLY)
            .itemOutputs(stack(id, count))
            .duration(seconds * SECONDS)
            .eut(eut);
        if (recipe.addTo(assemblerRecipes)
            .isEmpty()) LOG.warn("Assembler rejected refinedstorage:{}", id);
    }

    private static void solder(String id, int program, long eut, boolean clean, ItemStack... inputs) {
        if (!valid(id, inputs)) return;
        var recipe = GTValues.RA.stdBuilder()
            .itemInputs(inputs)
            .circuit(program)
            .itemOutputs(one(id))
            .fluidInputs(SubstituteFluidStack.soldering(HALF_INGOTS))
            .duration(10 * SECONDS)
            .eut(eut);
        if (clean) recipe.requiresCleanRoom();
        if (recipe.addTo(circuitAssemblerRecipes)
            .isEmpty()) LOG.warn("Circuit assembler rejected refinedstorage:{}", id);
    }

    private static boolean valid(String id, ItemStack[] inputs) {
        // GT may otherwise truncate a missing ingredient and register a cheaper recipe.
        for (int i = 0; i < inputs.length; i++) {
            if (inputs[i] == null || inputs[i].getItem() == null || inputs[i].stackSize <= 0) {
                LOG.warn("Skipping refinedstorage:{} because ingredient {} is unavailable", id, i + 1);
                return false;
            }
        }
        return true;
    }
}
