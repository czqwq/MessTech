package com.MessTech.common.machine.tardis;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.common.ForgeModContainer;

import com.gtnewhorizon.structurelib.event.BlockChangeNotifier;

/**
 * Server-thread bulk placement for the fixed casing palette. The controller and live ports always go through
 * StructureLib. Finalise even a partially written chunk before returning it to the provider.
 */
final class TardisCreativeChunk implements AutoCloseable {

    private final WorldServer world;
    private final Chunk chunk;
    private final ExtendedBlockStorage[] sections;
    private final boolean sky;
    private final boolean watched;
    private final boolean direct;
    private final boolean[] notified;
    private final int[] opaqueTop = new int[256];
    private int changes;

    TardisCreativeChunk(WorldServer world, Chunk chunk) {
        this.world = world;
        this.chunk = chunk;
        sections = chunk.getBlockStorageArray();
        direct = sections.length * 16 == world.getHeight();
        sky = !world.provider.hasNoSky;
        watched = world.getPlayerManager()
            .func_152621_a(chunk.xPosition, chunk.zPosition);
        notified = new boolean[sections.length];
    }

    boolean place(TardisBlueprint.Cursor p, TardisMaterial material) {
        int x = p.x & 15;
        int z = p.z & 15;
        int y = p.y & 15;
        int index = p.y >> 4;
        Block block = material.block();
        int meta = material.meta();
        if (!direct || index < 0 || index >= sections.length || block.hasTileEntity(meta)) {
            return false;
        }
        ExtendedBlockStorage section = sections[index];
        if (section != null) {
            Block old = section.getBlockByExtId(x, y, z);
            if (old == block) return section.getExtBlockMetadata(x, y, z) == meta;
            if (old != Blocks.air) return false;
        }
        if (world.getTileEntity(p.x, p.y, p.z) != null) return false;
        if (section == null) {
            section = new ExtendedBlockStorage(index << 4, sky);
            sections[index] = section;
        }
        // Use the storage API so high block IDs, metadata, non-air and random-tick counts stay valid.
        section.func_150818_a(x, y, z, block);
        section.setExtBlockMetadata(x, y, z, meta);
        changes++;
        int column = (z << 4) | x;
        if (p.y >= opaqueTop[column] && block.getLightOpacity(world, p.x, p.y, p.z) > 0) {
            opaqueTop[column] = p.y + 1;
        }
        section.setExtBlocklightValue(x, y, z, block.getLightValue(world, p.x, p.y, p.z));
        if (sky) section.setExtSkylightValue(x, y, z, 0);
        BlockChangeNotifier.onBlockChange(world, chunk, p.x, p.y, p.z, Blocks.air, block, 0, meta);

        // Forge switches to whole sections at the clumping threshold. Extra positions only grow its linear
        // duplicate search. Still flag every new section, including Y > 255 via Extended Height's PlayerInstance.
        if (watched && (changes <= Math.max(2, ForgeModContainer.clumpingThreshold) || !notified[index])) {
            world.markBlockForUpdate(p.x, p.y, p.z);
            notified[index] = true;
        }
        return true;
    }

    @Override
    public void close() {
        if (changes == 0) return;
        chunk.setChunkModified();
        // generateSkylightMap writes positive values only. Clear previously exposed sky below the new roof.
        for (int column = 0; column < 256; column++) {
            int top = opaqueTop[column];
            if (!sky || top <= chunk.heightMap[column]) continue;
            for (int y = top - 1; y >= chunk.heightMap[column]; y--) {
                ExtendedBlockStorage section = sections[y >> 4];
                if (section == null) {
                    y &= ~15;
                    continue;
                }
                section.setExtSkylightValue(column & 15, y & 15, column >> 4, 0);
            }
        }
        chunk.generateSkylightMap();
        // Vanilla starts its height scan one block below the last section's ceiling.
        for (int i = 0; i < 256; i++) {
            chunk.heightMap[i] = Math.max(chunk.heightMap[i], opaqueTop[i]);
        }
        chunk.resetRelightChecks();
    }
}
