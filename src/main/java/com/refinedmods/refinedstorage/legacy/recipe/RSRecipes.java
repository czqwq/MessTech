package com.refinedmods.refinedstorage.legacy.recipe;

import static com.refinedmods.refinedstorage.legacy.RSContent.stack;
import static com.refinedmods.refinedstorage.legacy.RefinedStorage.LOG;
import static gregtech.api.enums.TierEU.RECIPE_EV;
import static gregtech.api.enums.TierEU.RECIPE_HV;
import static gregtech.api.enums.TierEU.RECIPE_LV;
import static gregtech.api.enums.TierEU.RECIPE_MV;
import static gregtech.api.recipe.RecipeMaps.assemblerRecipes;
import static gregtech.api.util.GTRecipeBuilder.SECONDS;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

import cpw.mods.fml.common.registry.GameRegistry;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.util.GTOreDictUnificator;

/** The basic assembler has six inputs. Reserve one for the selector, even on higher-tier machines. */
public final class RSRecipes {

    private static final int ASSEMBLY = 15;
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
        assemble("quartz_enriched_iron", 4, 5, Materials.Iron.getIngots(3), Materials.CertusQuartz.getDust(1));
        assemble("quartz_enriched_copper", 4, 5, Materials.Copper.getIngots(3), Materials.CertusQuartz.getDust(1));
        assemble(
            "silicon",
            8,
            5,
            new ItemStack(Blocks.sand, 4),
            new ItemStack(Items.coal, 2),
            Materials.CertusQuartz.getDust(2));
        assemble("processor_binding", 8, 5, new ItemStack(Items.string, 2), Materials.Rubber.getPlates(1));

        processor("basic", Materials.Iron.getPlates(1));
        processor("improved", Materials.Gold.getPlates(1));
        processor("advanced", Materials.Diamond.getGems(1));
        assemble(
            "construction_core",
            2,
            5,
            stack("basic_processor", 2),
            Materials.CertusQuartz.getDust(4),
            redstone(2));
        assemble("destruction_core", 2, 5, stack("basic_processor", 2), new ItemStack(Items.quartz, 4), redstone(2));
        assemble(
            "machine_casing",
            1,
            5,
            stack("quartz_enriched_iron", 4),
            Materials.Steel.getPlates(4),
            circuits(Materials.LV, 1));
        assemble(
            "cable",
            8,
            5,
            stack("quartz_enriched_copper", 3),
            Materials.Rubber.getPlates(2),
            glass(2),
            redstone(2));
        assemble("wrench", 1, 5, stack("quartz_enriched_iron", 6), one("basic_processor"), screws(2));
    }

    private static void processor(String grade, ItemStack substrate) {
        String finished = grade + "_processor";
        String raw = "raw_" + finished;
        // The LV circuit assembler itself needs a better circuit. Keep all three grades on the ordinary assembler.
        assemble(
            raw,
            2,
            10,
            stack("processor_binding", 2),
            stack("silicon", 2),
            substrate,
            redstone(2),
            circuits(Materials.LV, 1));
        GameRegistry.addSmelting(one(raw), one(finished), 0.0F);
    }

    private static void storage() {
        assemble(
            "storage_housing",
            1,
            5,
            one("quartz_enriched_iron"),
            glass(1),
            Materials.Steel.getPlates(2),
            Materials.Tin.getPlates(1));

        StorageTier lv = new StorageTier(
            "1k",
            "64b",
            Materials.LV,
            RECIPE_LV,
            "basic_processor",
            ItemList.Electric_Pump_LV);
        StorageTier mv = new StorageTier(
            "4k",
            "256b",
            Materials.MV,
            RECIPE_MV,
            "improved_processor",
            ItemList.Electric_Pump_MV);
        StorageTier hv = new StorageTier(
            "16k",
            "1024b",
            Materials.HV,
            RECIPE_HV,
            "advanced_processor",
            ItemList.Electric_Pump_HV);
        StorageTier ev = new StorageTier(
            "64k",
            "4096b",
            Materials.EV,
            RECIPE_EV,
            "advanced_processor",
            ItemList.Electric_Pump_EV);
        lv.register(null);
        mv.register(lv);
        hv.register(mv);
        ev.register(hv);
    }

    private record StorageTier(String item, String fluid, Materials tier, long eut, String processor, ItemList pump) {

        private void register(StorageTier previous) {
            for (boolean fluids : new boolean[] { false, true }) {
                String base = prefix(fluids);
                if (previous == null) {
                    part(fluids, Materials.CertusQuartz.getDust(2));
                } else {
                    part(fluids, circuits(previous.tier, 8));
                    // Only the feed changes. Loose components cannot bypass the target circuit or voltage.
                    part(fluids, stack(previous.prefix(fluids) + "part", 4));
                }
                WorkbenchRecipes.media(base);
            }
        }

        private String prefix(boolean fluids) {
            return fluids ? fluid + "_fluid_storage_" : item + "_storage_";
        }

        private void part(boolean fluids, ItemStack feed) {
            recipe(
                prefix(fluids) + "part",
                1,
                10,
                fluids ? FLUID_PART : ITEM_PART,
                eut,
                circuits(tier, tier == Materials.LV ? 1 : 2),
                feed,
                one(processor),
                stack("quartz_enriched_copper", 2),
                fluids ? pump.get(1) : stack("silicon", 2));
        }
    }

    private static void network() {
        assemble(
            "controller",
            1,
            10,
            one("machine_casing"),
            circuits(Materials.LV, 2),
            stack("advanced_processor", 2),
            stack("cable", 2),
            redstone(4));
        assemble(
            "disk_drive",
            1,
            5,
            one("machine_casing"),
            one("advanced_processor"),
            stack("cable", 2),
            new ItemStack(Blocks.chest),
            one("storage_housing"));
        // Never use a drive as an ingredient: it may already hold disks.
        assemble(
            "disk_interface",
            1,
            5,
            one("machine_casing"),
            stack("storage_housing", 2),
            one("construction_core"),
            one("destruction_core"),
            one("basic_processor"));
        assemble(
            "detector",
            1,
            10,
            one("machine_casing"),
            ItemList.Sensor_LV.get(1),
            new ItemStack(Blocks.redstone_torch),
            one("improved_processor"));
        assemble(
            "relay",
            1,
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
            5,
            one("machine_casing"),
            stack("cable", 2),
            one("construction_core"),
            one("destruction_core"),
            one("improved_processor"));
        assemble(
            "exposer",
            1,
            10,
            one("machine_casing"),
            stack("cable", 2),
            one("construction_core"),
            one("destruction_core"),
            one("advanced_processor"));
        assemble(
            "external_storage",
            1,
            10,
            one("cable"),
            one("construction_core"),
            one("destruction_core"),
            new ItemStack(Blocks.chest),
            ItemList.Electric_Piston_LV.get(1));
        assemble(
            "constructor",
            1,
            10,
            one("cable"),
            one("construction_core"),
            one("improved_processor"),
            ItemList.Robot_Arm_LV.get(1),
            Materials.Diamond.getGems(2));
        assemble(
            "destructor",
            1,
            10,
            one("cable"),
            one("destruction_core"),
            one("improved_processor"),
            ItemList.Electric_Motor_LV.get(1),
            Materials.Diamond.getGems(2));
        assemble(
            "autocrafter",
            1,
            10,
            ItemList.Machine_LV_Assembler.get(1),
            one("machine_casing"),
            one("construction_core"),
            one("destruction_core"),
            stack("advanced_processor", 2));
    }

    private static void bus(String id, String core) {
        assemble(
            id,
            1,
            10,
            one("cable"),
            one(core),
            one("improved_processor"),
            ItemList.Electric_Piston_LV.get(1),
            ItemList.Electric_Pump_LV.get(1));
    }

    private static void terminals() {
        // The GT screen cover uses aluminium. Assemble the display directly from glass and RS components.
        assemble(
            "storage_monitor",
            1,
            10,
            one("machine_casing"),
            glass(1),
            one("cable"),
            one("basic_processor"),
            new ItemStack(Blocks.redstone_torch));
        assemble(
            "grid",
            1,
            20,
            one("machine_casing"),
            glass(2),
            stack("improved_processor", 2),
            one("construction_core"),
            one("destruction_core"));
        assemble(
            "pattern",
            1,
            5,
            stack("quartz_enriched_iron", 3),
            glass(3),
            Materials.Tin.getPlates(1),
            one("silicon"));
        assemble(
            "portable_grid",
            1,
            10,
            one("machine_casing"),
            glass(2),
            one("1k_storage_part"),
            ItemList.Battery_Buffer_1by1_LV.get(1),
            one("advanced_processor"));
        assemble(
            "autocrafter_manager",
            1,
            10,
            one("machine_casing"),
            glass(1),
            stack("advanced_processor", 2),
            ItemList.Robot_Arm_LV.get(1),
            stack("cable", 2));
        assemble(
            "autocrafting_monitor",
            1,
            10,
            one("machine_casing"),
            glass(1),
            stack("improved_processor", 2),
            new ItemStack(Items.clock),
            stack("cable", 2));
    }

    private static void wireless() {
        assemble(
            "wireless_transmitter",
            1,
            3,
            one("cable"),
            one("improved_processor"),
            ItemList.Emitter_LV.get(1),
            screws(2),
            new ItemStack(Items.ender_pearl));
        handheld("wireless_grid", one("construction_core"));
        handheld("wireless_autocrafting_monitor", new ItemStack(Items.clock));
        endpoint("network_receiver", ItemList.Sensor_LV);
        endpoint("network_transmitter", ItemList.Emitter_LV);
    }

    private static void handheld(String id, ItemStack function) {
        assemble(
            id,
            1,
            10,
            glass(1),
            one("advanced_processor"),
            ItemList.Emitter_LV.get(1),
            ItemList.Battery_Buffer_1by1_LV.get(1),
            function);
    }

    private static void endpoint(String id, ItemList transducer) {
        assemble(
            id,
            1,
            10,
            one("machine_casing"),
            stack("cable", 2),
            new ItemStack(Items.ender_pearl, 4),
            stack("advanced_processor", 2),
            transducer.get(1));
    }

    private static void security() {
        assemble(
            "configuration_card",
            1,
            5,
            one("improved_processor"),
            Materials.Tin.getPlates(1),
            Materials.Gold.getPlates(2),
            redstone(1));
        assemble(
            "network_card",
            1,
            5,
            one("advanced_processor"),
            Materials.Tin.getPlates(1),
            Materials.Gold.getPlates(2),
            ItemList.Emitter_LV.get(1));
        assemble(
            "security_card",
            1,
            5,
            one("advanced_processor"),
            Materials.Tin.getPlates(1),
            Materials.Gold.getPlates(2),
            redstone(1),
            glass(1));
        assemble(
            "security_manager",
            1,
            10,
            one("machine_casing"),
            glass(1),
            ItemList.Sensor_LV.get(1),
            stack("advanced_processor", 2),
            new ItemStack(Blocks.chest));
    }

    private static void upgrades() {
        assemble(
            "upgrade",
            1,
            5,
            stack("quartz_enriched_iron", 2),
            one("improved_processor"),
            redstone(1),
            Materials.Gold.getPlates(2),
            Materials.Copper.getPlates(3));
        assemble(
            "speed_upgrade",
            1,
            5,
            one("upgrade"),
            ItemList.Electric_Motor_LV.get(1),
            one("basic_processor"),
            one("advanced_processor"),
            Materials.Copper.getPlates(2));
        assemble(
            "stack_upgrade",
            1,
            5,
            stack("speed_upgrade", 4),
            one("1k_storage_part"),
            ItemList.Conveyor_Module_LV.get(1));
        assemble(
            "regulator_upgrade",
            1,
            5,
            one("upgrade"),
            ItemList.Sensor_LV.get(1),
            redstone(2),
            one("improved_processor"));
        assemble(
            "range_upgrade",
            1,
            5,
            one("upgrade"),
            new ItemStack(Items.ender_pearl),
            Materials.Copper.getPlates(2),
            Materials.CertusQuartz.getDust(1));
        assemble(
            "autocrafting_upgrade",
            1,
            5,
            one("upgrade"),
            stack("1k_storage_part", 2),
            new ItemStack(Blocks.crafting_table),
            one("construction_core"));
    }

    private static ItemStack one(String id) {
        return stack(id, 1);
    }

    private static ItemStack redstone(int count) {
        return new ItemStack(Items.redstone, count);
    }

    private static ItemStack glass(int count) {
        return new ItemStack(Blocks.glass, count);
    }

    private static ItemStack screws(int count) {
        return GTOreDictUnificator.get(OrePrefixes.screw, Materials.Steel, count);
    }

    private static ItemStack circuits(Materials tier, int count) {
        return GTOreDictUnificator.get(OrePrefixes.circuit, tier, count);
    }

    private static void assemble(String id, int count, int seconds, ItemStack... inputs) {
        recipe(id, count, seconds, ASSEMBLY, RECIPE_LV, inputs);
    }

    private static void recipe(String id, int count, int seconds, int program, long eut, ItemStack... inputs) {
        if (inputs.length > 5) throw new IllegalArgumentException("Too many assembler inputs for " + id);
        // GT may otherwise truncate a missing ingredient and register a cheaper recipe.
        for (int i = 0; i < inputs.length; i++) {
            if (inputs[i] == null || inputs[i].getItem() == null || inputs[i].stackSize <= 0) {
                LOG.warn("Skipping refinedstorage:{} because ingredient {} is unavailable", id, i + 1);
                return;
            }
        }
        if (GTValues.RA.stdBuilder()
            .itemInputs(inputs)
            .circuit(program)
            .itemOutputs(stack(id, count))
            .duration(seconds * SECONDS)
            .eut(eut)
            .addTo(assemblerRecipes)
            .isEmpty()) LOG.warn("Assembler rejected refinedstorage:{}", id);
    }
}
