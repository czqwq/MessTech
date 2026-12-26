package com.MessTech.common.machine.tardis;

import static com.MessTech.common.machine.tardis.TardisBlueprint.CONTROLLER;
import static com.MessTech.common.machine.tardis.TardisLayout.CHUNKS;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;

import com.gtnewhorizon.structurelib.structure.IStructureElement.PlaceResult;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureUtility;

import gregtech.api.threads.RunnableMachineUpdate;

/** A resumable placement cursor. Survival calls never retain the actor, inventory or a borrowed chunk. */
final class TardisBuilder implements AutoCloseable {

    private static final int PLACEMENTS = 2048;
    private static final int CHECKS = 65_536;
    private static final long NANOS = 5_000_000L;

    private final TardisLayout layout;
    private final WorldServer world;
    private final TardisChunks chunks;
    private int index;
    private TardisBlueprint.Cursor point;
    private int processed;
    private boolean creative;
    private TardisSurvey.Problem problem;

    TardisBuilder(TardisLayout layout, WorldServer world) {
        this.layout = layout;
        this.world = world;
        chunks = new TardisChunks(world);
    }

    boolean creative() {
        return creative;
    }

    int processed() {
        return processed;
    }

    TardisSurvey.Problem problem() {
        return problem;
    }

    void startCreative() {
        creative = true;
        problem = null;
    }

    @Override
    public void close() {
        creative = false;
        chunks.close();
    }

    /** Return -1 only after the last column. A zero result is retryable. */
    int build(int budget, ISurvivalBuildEnvironment env) {
        if (env == null && !creative) return 0;
        if (env != null) close();
        boolean updates = RunnableMachineUpdate.isCurrentThreadEnabled();
        // GT's default update walks the whole connected casing graph. The controller schedules its own survey.
        RunnableMachineUpdate.setCurrentThreadEnabled(false);
        try {
            return place(Math.min(budget, PLACEMENTS), env);
        } finally {
            RunnableMachineUpdate.setCurrentThreadEnabled(updates);
            if (!creative) chunks.close();
        }
    }

    private int place(int budget, ISurvivalBuildEnvironment env) {
        long deadline = System.nanoTime() + NANOS;
        int placed = 0;
        int checked = 0;
        problem = null;
        while (index < CHUNKS && placed < budget) {
            int chunk = TardisLayout.orderedChunk(index);
            if (point == null) point = TardisBlueprint.get().new Cursor(layout, chunk);
            if (point.id != 0) {
                Chunk target = chunks.open(layout.chunkX(chunk), layout.chunkZ(chunk), true);
                if (target == null) return blocked(placed, true);
                while (point.id != 0) {
                    if (point.id < CONTROLLER) {
                        TardisMaterial material = TardisMaterial.get(point.id);
                        if (!material.matches(target, point)) {
                            if (!placeOne(material, env) || !material.matches(target, point)) {
                                return blocked(placed, false);
                            }
                            placed++;
                        }
                    }
                    point.advance();
                    processed++;
                    checked++;
                    if (placed >= budget || checked >= CHECKS
                        || ((checked & 63) == 0 && System.nanoTime() >= deadline)) {
                        return placed;
                    }
                }
            }
            chunks.close();
            point = null;
            index++;
            if (System.nanoTime() >= deadline) return placed;
        }
        if (index < CHUNKS) return placed;
        close();
        return placed == 0 ? -1 : placed;
    }

    private int blocked(int placed, boolean unloaded) {
        problem = new TardisSurvey.Problem(point, unloaded);
        close();
        return placed;
    }

    private boolean placeOne(TardisMaterial material, ISurvivalBuildEnvironment env) {
        int x = point.x;
        int y = point.y;
        int z = point.z;
        if (world.getTileEntity(x, y, z) != null) return false;
        if (env == null) {
            return world.isAirBlock(x, y, z) && world.setBlock(x, y, z, material.block(), material.meta(), 2);
        }
        EntityPlayer player = env.getActor();
        if (player == null || !world.canMineBlock(player, x, y, z)) return false;
        PlaceResult result = StructureUtility.survivalPlaceBlock(
            material.block(),
            material.meta(),
            world,
            x,
            y,
            z,
            env.getSource(),
            player,
            player::addChatMessage);
        return result == PlaceResult.ACCEPT || result == PlaceResult.ACCEPT_STOP;
    }
}
