package com.MessTech.common.machine.tardis;

import static com.MessTech.common.machine.tardis.TardisBlueprint.CONTROLLER;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;

import com.gtnewhorizon.structurelib.StructureLibAPI;
import com.gtnewhorizon.structurelib.structure.AutoPlaceEnvironment;
import com.gtnewhorizon.structurelib.structure.IItemSource;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.IStructureElement.PlaceResult;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureUtility;

import gregtech.api.threads.RunnableMachineUpdate;

/** A resumable placement cursor. Survival calls never retain the actor, inventory or a borrowed chunk. */
final class TardisBuilder implements AutoCloseable {

    private static final int SURVIVAL_PLACEMENTS = 2048;
    private static final int CHECKS = 65_536;
    private static final long SURVIVAL_NANOS = 5_000_000L;
    private static final long CREATIVE_FIRST_NANOS = 200_000_000L;
    private static final long CREATIVE_TICK_NANOS = 25_000_000L;

    private final TardisStructure owner;
    private final Casing[] palette = new Casing[CONTROLLER];
    private final List<IStructureElement<MTTardisBox>> elements = new ArrayList<>();
    private IStructureElement<MTTardisBox>[] column;
    private ItemStack creativeTrigger;
    private TardisCreativeChunk fast;
    private int columnTop;
    private int columnX;
    private int columnZ;
    private final TardisLayout layout;
    private final WorldServer world;
    private final TardisChunks chunks;
    private int index;
    private TardisBlueprint.Cursor point;
    private int processed;
    private boolean creative;
    private boolean repairing;
    private TardisSurvey.Problem problem;

    TardisBuilder(TardisStructure owner, TardisLayout layout, WorldServer world) {
        this.owner = owner;
        for (int i = 1; i < CONTROLLER; i++) palette[i] = new Casing(TardisMaterial.get(i));
        this.layout = layout;
        this.world = world;
        chunks = new TardisChunks(world);
    }

    boolean creative() {
        return creative;
    }

    int processed() {
        return Math.min(processed, layout.plan().blocks);
    }

    TardisSurvey.Problem problem() {
        return problem;
    }

    void startCreative(ItemStack trigger) {
        creativeTrigger = trigger == null ? null : trigger.copy();
        creative = true;
        problem = null;
    }

    // Do the first burst on the click itself. Bound subsequent server ticks even when generating new terrain.
    void buildCreative(TardisSurvey survey, boolean first) {
        // A tool may still be inside Forge's item-use transaction. Let it commit the five ports first.
        if (world.captureBlockSnapshots) return;
        long deadline = System.nanoTime() + (first ? CREATIVE_FIRST_NANOS : CREATIVE_TICK_NANOS);
        int remaining = first ? 64 : 32;
        boolean updates = RunnableMachineUpdate.isCurrentThreadEnabled();
        RunnableMachineUpdate.setCurrentThreadEnabled(false);
        try {
            while (index < layout.plan().chunkCount) {
                int chunk = layout.plan()
                    .orderedChunk(index);
                if (repairing && !survey.needsCheck(chunk)) {
                    index++;
                    continue;
                }
                boolean resume = point != null;
                if (!resume) point = layout.cursor(chunk);
                Chunk target = null;
                if (resume || point.id != 0) {
                    target = openForBuild(chunk);
                    if (target == null) {
                        blocked(0, true);
                        return;
                    }
                    try (TardisCreativeChunk batch = new TardisCreativeChunk(world, target)) {
                        fast = batch;
                        while (point.id != 0) {
                            walkColumn(creativeTrigger, Integer.MAX_VALUE, null);
                            if (problem != null) {
                                creative = false;
                                return;
                            }
                        }
                    } finally {
                        fast = null;
                    }
                    remaining--;
                }
                // Verify against the real chunk while it is still borrowed, including a prior survival prefix.
                if (!survey.verifyBuiltChunk(chunk, target)) {
                    problem = survey.problem();
                    // A callback changed something we already visited. Rewind for a clean retry.
                    point = null;
                    index = 0;
                    processed = 0;
                    creative = false;
                    return;
                }
                chunks.close();
                point = null;
                index++;
                if (remaining == 0 || System.nanoTime() >= deadline) break;
            }
            if (index == layout.plan().chunkCount) {
                // Generating a neighbouring chunk can populate a village through an already checked column.
                // Give only invalidated chunks one more pass. Never loop on a persistent obstruction.
                if (!repairing && !survey.ready()) {
                    index = 0;
                    repairing = true;
                } else {
                    creative = false;
                }
            }
        } finally {
            RunnableMachineUpdate.setCurrentThreadEnabled(updates);
            chunks.close();
        }
    }

    @Override
    public void close() {
        creative = false;
        chunks.close();
    }

    /** Return -1 only after the last column. A zero result is retryable. */
    int build(ItemStack trigger, int budget, ISurvivalBuildEnvironment env) {
        if (env == null || env.getActor() == null || creative) return 0;
        boolean updates = RunnableMachineUpdate.isCurrentThreadEnabled();
        // GT's default update walks the whole connected casing graph. The controller schedules its own survey.
        RunnableMachineUpdate.setCurrentThreadEnabled(false);
        try {
            return place(trigger, Math.min(budget, SURVIVAL_PLACEMENTS), env);
        } finally {
            RunnableMachineUpdate.setCurrentThreadEnabled(updates);
            chunks.close();
        }
    }

    private int place(ItemStack trigger, int budget, ISurvivalBuildEnvironment env) {
        long deadline = System.nanoTime() + SURVIVAL_NANOS;
        int placed = 0;
        int checked = 0;
        problem = null;
        while (index < layout.plan().chunkCount && placed < budget) {
            int chunk = layout.plan()
                .orderedChunk(index);
            if (point == null) point = layout.cursor(chunk);
            if (point.id != 0) {
                Chunk target = openForBuild(chunk);
                if (target == null) return blocked(placed, true);
                while (point.id != 0) {
                    int before = processed;
                    placed += walkColumn(trigger, budget - placed, env);
                    if (problem != null) return placed;
                    checked += processed - before;
                    if (placed >= budget || checked >= CHECKS || System.nanoTime() >= deadline) return placed;
                }
            }
            chunks.close();
            point = null;
            index++;
            if (System.nanoTime() >= deadline) return placed;
        }
        if (index < layout.plan().chunkCount) return placed;
        close();
        return placed == 0 ? -1 : placed;
    }

    private Chunk openForBuild(int chunk) {
        int cx = layout.chunkX(chunk);
        int cz = layout.chunkZ(chunk);
        Chunk target = chunks.open(cx, cz, true);
        if (target == null) return null;
        // Vanilla decorates a terrain chunk once its 2x2 neighbourhood is present. A decorator can use
        // the new roof as ground level and carve into the build. Populate before raising the height map.
        // Stay within the blueprint and only borrow neighbours that have placements of their own.
        try (TardisChunks terrain = new TardisChunks(world)) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if ((dx == 0 && dz == 0) || world.theChunkProviderServer.chunkExists(cx + dx, cz + dz)) continue;
                    int neighbour = chunk + dx + dz * layout.plan().side;
                    if (neighbour < 0 || neighbour >= layout.plan().chunkCount
                        || layout.chunkX(neighbour) != cx + dx
                        || layout.cursor(neighbour).id == 0) continue;
                    if (terrain.open(cx + dx, cz + dz, true) == null) return null;
                }
            }
        }
        return target;
    }

    private int blocked(int placed, boolean unloaded) {
        problem = new TardisSurvey.Problem(point, unloaded);
        close();
        return placed;
    }

    IStructureElement<MTTardisBox>[] column() {
        return column;
    }

    boolean contains(int a, int b, int c) {
        if (a != 0 || c != 0 || b < 0) return false;
        int id = layout.plan()
            .material(columnX, columnTop - b, columnZ);
        return id > 0 && id < CONTROLLER;
    }

    private void advance() {
        point.advance();
        processed++;
    }

    // A StructureLib B step resets A. This keeps holes empty without materialising a 1025 x 249 x 1025 array.
    @SuppressWarnings("unchecked")
    private int walkColumn(ItemStack trigger, int budget, ISurvivalBuildEnvironment env) {
        if (point.id >= CONTROLLER) {
            advance();
            return 0;
        }
        TardisBlueprint plan = layout.plan();
        columnX = layout.modelX(point.x, point.z);
        columnZ = layout.modelZ(point.x, point.z);
        columnTop = point.y - layout.floor();
        elements.clear();
        TardisBlueprint.Cursor next = plan.new Cursor(point);
        int previousY = point.y;
        while (next.id > 0 && next.id < CONTROLLER && next.x == point.x && next.z == point.z) {
            if (next.y != previousY) elements.add(StructureUtility.<MTTardisBox>step(0, previousY - next.y, 0));
            elements.add(palette[next.id]);
            previousY = next.y;
            next.advance();
        }
        column = elements.toArray(new IStructureElement[0]);
        int before = processed;
        try {
            int placed = owner
                .buildColumn(trigger, -columnX, columnTop - plan.controllerY, columnZ - plan.controllerZ, budget, env);
            if (processed == before && problem == null) problem = new TardisSurvey.Problem(point, true);
            return Math.max(0, placed);
        } finally {
            column = null;
        }
    }

    private final class Casing implements IStructureElement<MTTardisBox> {

        private final TardisMaterial material;
        private final IStructureElement<MTTardisBox> element;

        Casing(TardisMaterial material) {
            this.material = material;
            element = StructureUtility.ofBlock(material.block(), material.meta());
        }

        private boolean at(int x, int y, int z) {
            return problem == null && point.id != 0 && point.x == x && point.y == y && point.z == z;
        }

        @Override
        public boolean check(MTTardisBox machine, World w, int x, int y, int z) {
            return w.getBlock(x, y, z) == material.block() && w.getBlockMetadata(x, y, z) == material.meta();
        }

        @Override
        public boolean spawnHint(MTTardisBox machine, World w, int x, int y, int z, ItemStack trigger) {
            return element.spawnHint(machine, w, x, y, z, trigger);
        }

        @Override
        public boolean placeBlock(MTTardisBox machine, World w, int x, int y, int z, ItemStack trigger) {
            if (!at(x, y, z)) return false;
            // Coalesce ordinary air writes. Let the blueprint handle replaceable blocks and special placements.
            if (fast != null && fast.place(point, material)) {
                advance();
                return true;
            }
            if (!check(machine, w, x, y, z) && w.getTileEntity(x, y, z) == null
                && StructureLibAPI.isBlockTriviallyReplaceable(w, x, y, z, (EntityPlayer) null)) {
                element.placeBlock(machine, w, x, y, z, trigger);
            }
            if (check(machine, w, x, y, z)) {
                advance();
                return true;
            }
            problem = new TardisSurvey.Problem(point, false);
            return false;
        }

        @Override
        public PlaceResult survivalPlaceBlock(MTTardisBox machine, World w, int x, int y, int z, ItemStack trigger,
            AutoPlaceEnvironment env) {
            if (!at(x, y, z)) return PlaceResult.REJECT;
            if (check(machine, w, x, y, z)) {
                advance();
                return PlaceResult.SKIP;
            }
            EntityPlayer player = env.getActor();
            PlaceResult result = PlaceResult.REJECT;
            if (player != null && world.canMineBlock(player, x, y, z) && w.getTileEntity(x, y, z) == null) {
                if (y == world.getHeight() - 1 && material.block()
                    .getMaterial()
                    .isSolid()) {
                    if (placeRoof(material, player, env.getSource(), x, y, z)) result = PlaceResult.ACCEPT;
                } else {
                    result = element.survivalPlaceBlock(machine, w, x, y, z, trigger, env);
                }
            }
            if (check(machine, w, x, y, z)) {
                advance();
                return result;
            }
            problem = new TardisSurvey.Problem(point, false);
            return PlaceResult.REJECT;
        }
    }

    // ItemBlock.onItemUse rejects solid blocks at the inclusive ceiling, even with Extended Height.
    // Only the roof cap can reach this level. Use the normal ItemBlock placement and Forge place event.
    private boolean placeRoof(TardisMaterial material, EntityPlayer player, IItemSource source, int x, int y, int z) {
        ItemStack stack = material.stack();
        int up = ForgeDirection.UP.ordinal();
        if (!(stack.getItem() instanceof ItemBlock item) || !world.isAirBlock(x, y, z)
            || !player.canPlayerEdit(x, y, z, up, stack)
            || !world.canPlaceEntityOnSide(material.block(), x, y, z, false, up, player, stack)
            || !source.takeOne(stack, true)) return false;
        BlockSnapshot snapshot = BlockSnapshot.getBlockSnapshot(world, x, y, z);
        if (!item.placeBlockAt(stack.copy(), player, world, x, y, z, up, 0.5F, 0.5F, 0.5F, material.meta())) {
            return false;
        }
        boolean paid = false;
        try {
            paid = !ForgeEventFactory.onPlayerBlockPlace(player, snapshot, ForgeDirection.UP)
                .isCanceled() && world.getBlock(x, y, z) == material.block()
                && world.getBlockMetadata(x, y, z) == material.meta()
                && source.takeOne(stack, false);
            return paid;
        } finally {
            if (!paid) snapshot.restore(true, false);
        }
    }
}
