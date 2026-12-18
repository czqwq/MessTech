package com.MessTech.common.machine.steam;

import java.util.EnumMap;
import java.util.Map;

import gregtech.api.enums.Textures.BlockIcons;
import gregtech.api.interfaces.IIconContainer;

/** Use the matching GT steam fronts where available, with distinct industrial fronts for the additional machines. */
final class MTSteamMachineFaces {

    private static final Map<MTSteamMachineType, MTSteamMachineFaces> FACES = new EnumMap<>(MTSteamMachineType.class);

    static {
        put(
            MTSteamMachineType.EXTRUDER,
            BlockIcons.OVERLAY_FRONT_PART_PROCESSOR,
            BlockIcons.OVERLAY_FRONT_PART_PROCESSOR_ACTIVE,
            BlockIcons.OVERLAY_FRONT_PART_PROCESSOR_GLOW,
            BlockIcons.OVERLAY_FRONT_PART_PROCESSOR_ACTIVE_GLOW);
        put(
            MTSteamMachineType.BENDER,
            BlockIcons.OVERLAY_FRONT_STEAM_HAMMER,
            BlockIcons.OVERLAY_FRONT_STEAM_HAMMER_ACTIVE,
            BlockIcons.OVERLAY_FRONT_STEAM_HAMMER_GLOW,
            BlockIcons.OVERLAY_FRONT_STEAM_HAMMER_ACTIVE_GLOW);
        put(
            MTSteamMachineType.ASSEMBLER,
            BlockIcons.OVERLAY_FRONT_COMPONENT_ASSEMBLY_LINE,
            BlockIcons.OVERLAY_FRONT_COMPONENT_ASSEMBLY_LINE_ACTIVE,
            BlockIcons.OVERLAY_FRONT_COMPONENT_ASSEMBLY_LINE_GLOW,
            BlockIcons.OVERLAY_FRONT_COMPONENT_ASSEMBLY_LINE_ACTIVE_GLOW);
        put(
            MTSteamMachineType.CIRCUIT_ASSEMBLER,
            BlockIcons.OVERLAY_FRONT_ASSEMBLY_MATRIX,
            BlockIcons.OVERLAY_FRONT_ASSEMBLY_MATRIX_ACTIVE,
            BlockIcons.OVERLAY_FRONT_ASSEMBLY_MATRIX_GLOW,
            BlockIcons.OVERLAY_FRONT_ASSEMBLY_MATRIX_ACTIVE_GLOW);
        put(
            MTSteamMachineType.LATHE,
            BlockIcons.OVERLAY_FRONT_MULTI_LATHE,
            BlockIcons.OVERLAY_FRONT_MULTI_LATHE_ACTIVE,
            BlockIcons.OVERLAY_FRONT_MULTI_LATHE_GLOW,
            BlockIcons.OVERLAY_FRONT_MULTI_LATHE_ACTIVE_GLOW);
        put(
            MTSteamMachineType.CUTTER,
            BlockIcons.OVERLAY_FRONT_CUTTING_CHAMBER,
            BlockIcons.OVERLAY_FRONT_CUTTING_CHAMBER_ACTIVE,
            BlockIcons.OVERLAY_FRONT_CUTTING_CHAMBER_GLOW,
            BlockIcons.OVERLAY_FRONT_CUTTING_CHAMBER_ACTIVE_GLOW);
        put(
            MTSteamMachineType.EXTRACTOR,
            BlockIcons.OVERLAY_FRONT_STEAM_EXTRACTOR,
            BlockIcons.OVERLAY_FRONT_STEAM_EXTRACTOR_ACTIVE,
            BlockIcons.OVERLAY_FRONT_STEAM_EXTRACTOR_GLOW,
            BlockIcons.OVERLAY_FRONT_STEAM_EXTRACTOR_ACTIVE_GLOW);
        put(
            MTSteamMachineType.FLUID_EXTRACTION,
            BlockIcons.OVERLAY_FRONT_INDUSTRIAL_EXTRACTOR,
            BlockIcons.OVERLAY_FRONT_INDUSTRIAL_EXTRACTOR_ACTIVE,
            BlockIcons.OVERLAY_FRONT_INDUSTRIAL_EXTRACTOR_GLOW,
            BlockIcons.OVERLAY_FRONT_INDUSTRIAL_EXTRACTOR_ACTIVE_GLOW);
        put(
            MTSteamMachineType.HAMMER,
            BlockIcons.OVERLAY_FRONT_STEAM_FORGE_HAMMER,
            BlockIcons.OVERLAY_FRONT_STEAM_FORGE_HAMMER_ACTIVE,
            BlockIcons.OVERLAY_FRONT_STEAM_FORGE_HAMMER_GLOW,
            BlockIcons.OVERLAY_FRONT_STEAM_FORGE_HAMMER_ACTIVE_GLOW);
        put(
            MTSteamMachineType.MACERATOR,
            BlockIcons.OVERLAY_FRONT_STEAM_MACERATOR,
            BlockIcons.OVERLAY_FRONT_STEAM_MACERATOR_ACTIVE,
            BlockIcons.OVERLAY_FRONT_STEAM_MACERATOR_GLOW,
            BlockIcons.OVERLAY_FRONT_STEAM_MACERATOR_ACTIVE_GLOW);
        put(
            MTSteamMachineType.ALLOY_SMELTER,
            BlockIcons.OVERLAY_FRONT_STEAM_ALLOY_SMELTER_MULTI,
            BlockIcons.OVERLAY_FRONT_STEAM_ALLOY_SMELTER_MULTI_ACTIVE,
            BlockIcons.OVERLAY_FRONT_STEAM_ALLOY_SMELTER_MULTI_GLOW,
            BlockIcons.OVERLAY_FRONT_STEAM_ALLOY_SMELTER_MULTI_ACTIVE_GLOW);
        put(
            MTSteamMachineType.CHEMICAL_BATH,
            BlockIcons.OVERLAY_FRONT_LARGE_CHEMICAL_REACTOR,
            BlockIcons.OVERLAY_FRONT_LARGE_CHEMICAL_REACTOR_ACTIVE,
            BlockIcons.OVERLAY_FRONT_LARGE_CHEMICAL_REACTOR_GLOW,
            BlockIcons.OVERLAY_FRONT_LARGE_CHEMICAL_REACTOR_ACTIVE_GLOW);
        put(
            MTSteamMachineType.FLUID_SOLIDIFIER,
            BlockIcons.OVERLAY_FRONT_MASS_SOLIDIFIER,
            BlockIcons.OVERLAY_FRONT_MASS_SOLIDIFIER_ACTIVE,
            BlockIcons.OVERLAY_FRONT_MASS_SOLIDIFIER_GLOW,
            BlockIcons.OVERLAY_FRONT_MASS_SOLIDIFIER_ACTIVE_GLOW);
        put(
            MTSteamMachineType.SIFTER,
            BlockIcons.OVERLAY_FRONT_ORE_FACTORY,
            BlockIcons.OVERLAY_FRONT_ORE_FACTORY_ACTIVE,
            BlockIcons.OVERLAY_FRONT_ORE_FACTORY_GLOW,
            BlockIcons.OVERLAY_FRONT_ORE_FACTORY_ACTIVE_GLOW);
        put(
            MTSteamMachineType.THERMAL_CENTRIFUGE,
            BlockIcons.OVERLAY_FRONT_MULTI_AUTOCLAVE,
            BlockIcons.OVERLAY_FRONT_MULTI_AUTOCLAVE_ACTIVE,
            BlockIcons.OVERLAY_FRONT_MULTI_AUTOCLAVE_GLOW,
            BlockIcons.OVERLAY_FRONT_MULTI_AUTOCLAVE_ACTIVE_GLOW);
        put(
            MTSteamMachineType.CENTRIFUGE,
            BlockIcons.OVERLAY_FRONT_STEAM_CENTRIFUGE,
            BlockIcons.OVERLAY_FRONT_STEAM_CENTRIFUGE_ACTIVE,
            BlockIcons.OVERLAY_FRONT_STEAM_CENTRIFUGE_GLOW,
            BlockIcons.OVERLAY_FRONT_STEAM_CENTRIFUGE_ACTIVE_GLOW);
        put(
            MTSteamMachineType.FLUID_HEATER,
            BlockIcons.OVERLAY_FRONT_HEAT_EXCHANGER,
            BlockIcons.OVERLAY_FRONT_HEAT_EXCHANGER_ACTIVE,
            BlockIcons.OVERLAY_FRONT_HEAT_EXCHANGER_GLOW,
            BlockIcons.OVERLAY_FRONT_HEAT_EXCHANGER_ACTIVE_GLOW);
        put(
            MTSteamMachineType.COMPRESSOR,
            BlockIcons.OVERLAY_FRONT_STEAM_COMPRESSOR,
            BlockIcons.OVERLAY_FRONT_STEAM_COMPRESSOR_ACTIVE,
            BlockIcons.OVERLAY_FRONT_STEAM_COMPRESSOR_GLOW,
            BlockIcons.OVERLAY_FRONT_STEAM_COMPRESSOR_ACTIVE_GLOW);
        put(
            MTSteamMachineType.FURNACE,
            BlockIcons.OVERLAY_FRONT_STEAM_FURNACE,
            BlockIcons.OVERLAY_FRONT_STEAM_FURNACE_ACTIVE,
            BlockIcons.OVERLAY_FRONT_STEAM_FURNACE_GLOW,
            BlockIcons.OVERLAY_FRONT_STEAM_FURNACE_ACTIVE_GLOW);
        put(
            MTSteamMachineType.ORE_WASHER,
            BlockIcons.OVERLAY_FRONT_STEAM_WASHER,
            BlockIcons.OVERLAY_FRONT_STEAM_WASHER_ACTIVE,
            BlockIcons.OVERLAY_FRONT_STEAM_WASHER_GLOW,
            BlockIcons.OVERLAY_FRONT_STEAM_WASHER_ACTIVE_GLOW);
    }

    final IIconContainer idle;
    final IIconContainer active;
    final IIconContainer idleGlow;
    final IIconContainer activeGlow;

    private MTSteamMachineFaces(IIconContainer idle, IIconContainer active, IIconContainer idleGlow,
        IIconContainer activeGlow) {
        this.idle = idle;
        this.active = active;
        this.idleGlow = idleGlow;
        this.activeGlow = activeGlow;
    }

    private static void put(MTSteamMachineType type, IIconContainer idle, IIconContainer active,
        IIconContainer idleGlow, IIconContainer activeGlow) {
        FACES.put(type, new MTSteamMachineFaces(idle, active, idleGlow, activeGlow));
    }

    static MTSteamMachineFaces of(MTSteamMachineType type) {
        return FACES.get(type);
    }
}
