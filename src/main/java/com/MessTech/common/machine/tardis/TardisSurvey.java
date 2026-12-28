package com.MessTech.common.machine.tardis;

import static com.MessTech.common.machine.tardis.TardisBlueprint.CONTROLLER;

import java.lang.ref.WeakReference;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;

import com.gtnewhorizon.structurelib.event.BlockChangeNotifier;

import gregtech.api.structure.error.PositionedStructureError;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrors;

/** A controller never trusts a saved "formed" flag. All world reads happen on the server thread. */
final class TardisSurvey implements AutoCloseable {

    private static final List<WeakReference<TardisSurvey>> WATCHERS = new CopyOnWriteArrayList<>();
    private static final int CHUNKS_PER_TICK = 16;
    private static final long NANOS_PER_TICK = 3_000_000L;

    static {
        BlockChangeNotifier.addListener((world, chunk, x, y, z, oldBlock, newBlock, oldMeta, newMeta) -> {
            if (world.isRemote || WATCHERS.isEmpty()) return;
            for (var ref : WATCHERS) {
                TardisSurvey survey = ref.get();
                if (survey != null && survey.world == world) survey.changed(x, y, z);
            }
        });
    }

    record Problem(int x, int y, int z, int material, boolean unloaded) {

        Problem(TardisBlueprint.Cursor point, boolean unloaded) {
            this(point.x, point.y, point.z, point.id, unloaded);
        }

        void report(List<StructureError> errors) {
            if (unloaded) errors.add(StructureErrors.of("machine.tardis.structure.unloaded"));
            String key = TardisMaterial.get(material)
                .stack()
                .getUnlocalizedName() + ".name";
            errors.add(new PositionedStructureError(x, y, z, List.of(key)));
        }
    }

    final TardisLayout layout;
    final WorldServer world;
    private final TardisBlueprint plan;
    private final BitSet pending;
    private int position;
    private int audit;
    private boolean portsChanged;
    private Problem problem;

    TardisSurvey(TardisLayout layout, WorldServer world) {
        this.layout = layout;
        this.world = world;
        plan = layout.plan();
        pending = new BitSet(plan.chunkCount);
        pending.set(0, plan.chunkCount);
        WATCHERS.removeIf(ref -> ref.get() == null);
        WATCHERS.add(new WeakReference<>(this));
    }

    @Override
    public void close() {
        WATCHERS.removeIf(ref -> ref.get() == null || ref.get() == this);
    }

    private void changed(int x, int y, int z) {
        int id = plan.material(layout.modelX(x, z), y - layout.floor(), layout.modelZ(x, z));
        if (id == 0) return;
        if (id >= CONTROLLER) {
            portsChanged = true;
            return;
        }
        pending.set(layout.chunkAt(x, z));
        if (problem != null && problem.x == x && problem.y == y && problem.z == z) problem = null;
    }

    boolean consumePortChange() {
        boolean changed = portsChanged;
        portsChanged = false;
        return changed;
    }

    boolean ready() {
        return pending.isEmpty();
    }

    boolean needsCheck(int chunk) {
        return pending.get(chunk);
    }

    int checked() {
        return plan.chunkCount - pending.cardinality();
    }

    Problem problem() {
        return problem;
    }

    /** Recheck a failed location after repairs, even if an editor bypassed World.setBlock. */
    void retry() {
        problem = null;
    }

    boolean verifyBuiltChunk(int index, Chunk chunk) {
        if (!inspect(layout.cursor(index), chunk)) {
            pending.set(index);
            return false;
        }
        pending.clear(index);
        if (position < plan.chunkCount && plan.orderedChunk(position) == index) position++;
        return true;
    }

    void tick(long tick) {
        if (ready()) {
            auditLoadedChunk();
            return;
        }
        if (problem != null) {
            if (tick % 100 != 0 || !world.blockExists(problem.x, problem.y, problem.z)) return;
            problem = null;
        }
        long deadline = System.nanoTime() + NANOS_PER_TICK;
        try (TardisChunks access = new TardisChunks(world)) {
            for (int n = 0; n < CHUNKS_PER_TICK && !ready(); n++) {
                int index = position < plan.chunkCount ? plan.orderedChunk(position) : pending.nextSetBit(0);
                if (pending.get(index)) {
                    TardisBlueprint.Cursor point = layout.cursor(index);
                    if (point.id != 0) {
                        Chunk chunk = access.open(layout.chunkX(index), layout.chunkZ(index), false);
                        if (!inspect(point, chunk)) return;
                    }
                    pending.clear(index);
                }
                if (position < plan.chunkCount) position++;
                if (System.nanoTime() >= deadline) break;
            }
        }
    }

    private boolean inspect(TardisBlueprint.Cursor point, Chunk chunk) {
        for (; point.id != 0; point.advance()) {
            if (point.id >= CONTROLLER) continue;
            if (chunk == null || !TardisMaterial.get(point.id)
                .matches(chunk, point)) {
                problem = new Problem(point, chunk == null);
                return false;
            }
        }
        return true;
    }

    /** Backstop for metadata-only edits. Never page in a distant chunk for this pass. */
    private void auditLoadedChunk() {
        for (int i = 0; i < CHUNKS_PER_TICK; i++) {
            int index = audit;
            audit = (audit + 1) % plan.chunkCount;
            int cx = layout.chunkX(index);
            int cz = layout.chunkZ(index);
            if (!world.theChunkProviderServer.chunkExists(cx, cz)) continue;
            Chunk chunk = world.theChunkProviderServer.provideChunk(cx, cz);
            if (!inspect(layout.cursor(index), chunk)) pending.set(index);
            return;
        }
    }
}
