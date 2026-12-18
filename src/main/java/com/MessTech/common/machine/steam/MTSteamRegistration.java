package com.MessTech.common.machine.steam;

import static net.minecraft.util.StatCollector.translateToLocal;

import com.MessTech.common.items.MTItemList;

/** Persistent GT machine IDs. Keep these independent of the order of the machine type enum. */
public final class MTSteamRegistration {

    public static final int LARGE_INPUT_ID = 32525;
    public static final int HUGE_INPUT_ID = 32526;

    private MTSteamRegistration() {}

    public static void loadMachines() {
        MTItemList.MTLargeSteamInputHatch
            .set(new MTLargeSteamInputHatch(LARGE_INPUT_ID, "MTLargeSteamInputHatch", name("hatch.largeInput")));
        MTItemList.MTHugeSteamInputHatch
            .set(new MTHugeSteamInputHatch(HUGE_INPUT_ID, "MTHugeSteamInputHatch", name("hatch.hugeInput")));

        machine(32500, MTItemList.MTSteamExtruder, MTSteamMachineType.EXTRUDER);
        machine(32501, MTItemList.MTSteamBender, MTSteamMachineType.BENDER);
        machine(32502, MTItemList.MTSteamAssembler, MTSteamMachineType.ASSEMBLER);
        machine(32503, MTItemList.MTSteamCircuitAssembler, MTSteamMachineType.CIRCUIT_ASSEMBLER);
        machine(32504, MTItemList.MTSteamLathe, MTSteamMachineType.LATHE);
        machine(32505, MTItemList.MTSteamCutter, MTSteamMachineType.CUTTER);
        machine(32506, MTItemList.MTSteamExtractor, MTSteamMachineType.EXTRACTOR);
        machine(32507, MTItemList.MTSteamFluidExtractor, MTSteamMachineType.FLUID_EXTRACTION);
        machine(32508, MTItemList.MTSteamForgeHammer, MTSteamMachineType.HAMMER);
        machine(32509, MTItemList.MTSteamMacerator, MTSteamMachineType.MACERATOR);
        machine(32510, MTItemList.MTSteamAlloySmelter, MTSteamMachineType.ALLOY_SMELTER);
        machine(32511, MTItemList.MTSteamChemicalBath, MTSteamMachineType.CHEMICAL_BATH);
        machine(32512, MTItemList.MTSteamFluidSolidifier, MTSteamMachineType.FLUID_SOLIDIFIER);
        machine(32513, MTItemList.MTSteamSifter, MTSteamMachineType.SIFTER);
        machine(32514, MTItemList.MTSteamThermalCentrifuge, MTSteamMachineType.THERMAL_CENTRIFUGE);
        machine(32515, MTItemList.MTSteamCentrifuge, MTSteamMachineType.CENTRIFUGE);
        machine(32516, MTItemList.MTSteamFluidHeater, MTSteamMachineType.FLUID_HEATER);
        machine(32517, MTItemList.MTSteamCompressor, MTSteamMachineType.COMPRESSOR);
        machine(32518, MTItemList.MTSteamFurnace, MTSteamMachineType.FURNACE);
        machine(32519, MTItemList.MTSteamOreWasher, MTSteamMachineType.ORE_WASHER);
    }

    private static void machine(int id, MTItemList item, MTSteamMachineType type) {
        item.set(new MTSteamMachine(id, item.name(), name(type.key), type));
    }

    private static String name(String key) {
        return translateToLocal("messtech.machine.steam." + key + ".name");
    }
}
