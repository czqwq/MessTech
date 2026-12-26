package com.MessTech.common.machine.tardis;

import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.EmptyChunk;
import net.minecraft.world.chunk.storage.AnvilChunkLoader;
import net.minecraft.world.gen.ChunkProviderServer;

/** Borrow at most one chunk at a time. Never queue a chunk already resident on entry for unload. */
final class TardisChunks implements AutoCloseable {

    private final WorldServer world;
    private final ChunkProviderServer provider;
    private Chunk borrowed;

    TardisChunks(WorldServer world) {
        this.world = world;
        provider = world.theChunkProviderServer;
    }

    Chunk open(int cx, int cz, boolean build) {
        if (borrowed != null && borrowed.xPosition == cx && borrowed.zPosition == cz && borrowed.isChunkLoaded) {
            return borrowed;
        }
        close();
        if (provider.chunkExists(cx, cz)) return provider.provideChunk(cx, cz);
        // Only a player-initiated construction may generate terrain. Fail closed for unknown storage backends.
        if (!build
            && !(provider.currentChunkLoader instanceof AnvilChunkLoader loader && loader.chunkExists(world, cx, cz)))
            return null;
        Chunk chunk = provider.loadChunk(cx, cz);
        if (chunk == null || chunk instanceof EmptyChunk || chunk.xPosition != cx || chunk.zPosition != cz) return null;
        borrowed = chunk;
        return chunk;
    }

    @Override
    public void close() {
        Chunk chunk = borrowed;
        borrowed = null;
        if (chunk == null || !chunk.isChunkLoaded) return;
        if (world.getPlayerManager()
            .func_152621_a(chunk.xPosition, chunk.zPosition)) return;
        // Forge's normal queue respects spawn and persistent tickets.
        provider.unloadChunksIfNotNearSpawn(chunk.xPosition, chunk.zPosition);
    }
}
