package com.MessTech.common.machine.tardis;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraft.world.chunk.Chunk;

import gregtech.api.GregTechAPI;
import gregtech.api.casing.Casings;

/** Indices are the material IDs in the preview. IDs 22..26 are handled by the StructureLib port row. */
record TardisMaterial(Block block, int meta) {

    private static final TardisMaterial[] PALETTE = { null, of(Casings.RobustTungstenSteelMachineCasing),
        of(Casings.MolecularCasing), of(Casings.AdvancedMolecularCasing), of(Casings.ReinforcedTemporalStructureCasing),
        of(Casings.ReinforcedSpatialStructureCasing), of(Casings.RefinedGraphiteBlock),
        of(Casings.CleanStainlessSteelMachineCasing), new TardisMaterial(GregTechAPI.sBlockTintedGlass, 0),
        new TardisMaterial(GregTechAPI.sBlockTintedGlass, 11), of(Casings.InfiniteSpacetimeEnergyBoundaryCasing),
        of(Casings.GallifreyanTimeDilationFieldGenerator), of(Casings.GallifreyanSpacetimeCompressionFieldGenerator),
        of(Casings.GallifreyanStabilisationFieldGenerator), of(Casings.MolecularCoil),
        of(Casings.ElectrumFluxCoilBlock), of(Casings.AwakenedDraconiumCoilBlock), of(Casings.SpacetimeAlteringCasing),
        of(Casings.TeleportationCasing), of(Casings.HollowCasing), of(Casings.ComputerCasing),
        of(Casings.AdvancedComputerCasing) };

    private static TardisMaterial of(Casings casing) {
        return new TardisMaterial(casing.getBlock(), casing.meta);
    }

    static TardisMaterial get(int id) {
        return PALETTE[id];
    }

    ItemStack stack() {
        return new ItemStack(block, 1, meta);
    }

    boolean matches(Chunk chunk, TardisBlueprint.Cursor point) {
        int x = point.x & 15;
        int z = point.z & 15;
        return chunk.getBlock(x, point.y, z) == block && chunk.getBlockMetadata(x, point.y, z) == meta;
    }
}
