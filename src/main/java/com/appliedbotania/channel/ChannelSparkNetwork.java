package com.appliedbotania.channel;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;

import com.appliedbotania.BotaniaApplie;

import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.tile.networking.TileController;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

public final class ChannelSparkNetwork {

    private static final Map<World, State> worlds = new IdentityHashMap<>();

    static void join(EntityChannelSpark spark) {
        State state = worlds.computeIfAbsent(spark.worldObj, world -> new State());
        if (state.sparks.add(spark)) state.dirty = true;
    }

    static void leave(EntityChannelSpark spark) {
        State state = worlds.get(spark.worldObj);
        if (state != null && state.sparks.remove(spark)) state.dirty = true;
    }

    static boolean near(EntityChannelSpark a, EntityChannelSpark b) {
        return a.getDistanceSqToEntity(b) <= (double) BotaniaApplie.radius * BotaniaApplie.radius;
    }

    @SubscribeEvent
    public void unload(ChunkEvent.Unload event) {
        State state = worlds.get(event.world);
        if (state == null) return;
        if (state.sparks
            .removeIf(s -> s.chunkCoordX == event.getChunk().xPosition && s.chunkCoordZ == event.getChunk().zPosition))
            state.dirty = true;
    }

    @SubscribeEvent
    public void unload(WorldEvent.Unload event) {
        State state = worlds.remove(event.world);
        if (state != null) state.bridges.values()
            .forEach(SparkBridge::close);
    }

    @SubscribeEvent
    public void tick(TickEvent.WorldTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.world.isRemote) return;
        State state = worlds.get(event.world);
        if (state == null || !state.dirty && event.world.getTotalWorldTime() % 40 != 0) return;
        state.dirty = false;
        state.rebuild();
        if (state.sparks.isEmpty()) worlds.remove(event.world);
    }

    static IGridNode endpoint(World world, int x, int y, int z, boolean main) {
        if (!world.blockExists(x, y, z)) return null;
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile == null || tile.isInvalid() || main != (tile instanceof TileController)) return null;
        if (tile instanceof IPartHost parts) {
            IPart cable = parts.getPart(ForgeDirection.UNKNOWN);
            if (cable != null && usable(cable.getGridNode(), false)) return cable.getGridNode();
            for (ForgeDirection dir : ForgeDirection.VALID_DIRECTIONS) {
                IPart part = parts.getPart(dir);
                if (part != null && usable(part.getGridNode(), false)) return part.getGridNode();
            }
            return null;
        }
        if (!(tile instanceof IGridHost host)) return null;
        IGridNode node = host.getGridNode(ForgeDirection.UP);
        if (!usable(node, main)) node = host.getGridNode(ForgeDirection.UNKNOWN);
        return usable(node, main) ? node : null;
    }

    private static boolean usable(IGridNode node, boolean main) {
        if (node == null || node.getGrid() == null) return false;
        if (main) return TileController.class.isInstance(node.getMachine());
        // The endpoint may be waiting for this very channel, so isActive() is not a prerequisite.
        return !TileController.class.isInstance(node.getMachine()) && !node.hasFlag(GridFlags.CANNOT_CARRY);
    }

    private static EnumSet<ForgeDirection> freeFaces(IGridNode controller) {
        EnumSet<ForgeDirection> free = EnumSet.noneOf(ForgeDirection.class);
        free.addAll(
            controller.getGridBlock()
                .getConnectableSides());
        free.remove(ForgeDirection.UNKNOWN);
        for (IGridConnection link : controller.getConnections()) free.remove(link.getDirection(controller));
        return free;
    }

    static long channels(EntityChannelSpark spark) {
        State state = worlds.get(spark.worldObj);
        if (state == null || !spark.bound) return 0;
        IGridNode node = endpoint(spark.worldObj, spark.x(), spark.y() - 1, spark.z(), spark.isMain());
        long total = 0;
        for (SparkBridge bridge : state.bridges.values()) {
            if ((bridge.controller == node || bridge.target == node) && bridge.live()) total += bridge.usedChannels();
        }
        return total;
    }

    private static final Comparator<EntityChannelSpark> ORDER = Comparator
        .comparingLong((EntityChannelSpark spark) -> spark.placed)
        .thenComparing(EntityChannelSpark::getUniqueID);

    private static final class State {

        final Set<EntityChannelSpark> sparks = new HashSet<>();
        final Map<IGridNode, SparkBridge> bridges = new IdentityHashMap<>();
        boolean dirty;

        void rebuild() {
            sparks.removeIf(s -> s.isDead || !s.addedToChunk);
            List<EntityChannelSpark> ordered = new ArrayList<>(sparks);
            ordered.sort(ORDER);
            Map<EntityChannelSpark, IGridNode> nodes = new IdentityHashMap<>();
            Map<ChunkCoordinates, Set<EntityChannelSpark>> buckets = new HashMap<>();
            for (EntityChannelSpark spark : ordered) {
                if (spark.bound) {
                    IGridNode node = endpoint(spark.worldObj, spark.x(), spark.y() - 1, spark.z(), spark.isMain());
                    if (node == null) continue;
                    nodes.put(spark, node);
                } else if (spark.isMain()) continue;
                buckets.computeIfAbsent(bucket(spark), key -> new HashSet<>())
                    .add(spark);
            }

            Map<IGridNode, IGridNode> desired = new LinkedHashMap<>();
            for (EntityChannelSpark start : ordered) {
                Set<EntityChannelSpark> bucket = buckets.get(bucket(start));
                if (bucket == null || !bucket.remove(start)) continue;
                ArrayDeque<EntityChannelSpark> queue = new ArrayDeque<>();
                queue.add(start);
                EntityChannelSpark main = null;
                List<EntityChannelSpark> targets = new ArrayList<>();
                while (!queue.isEmpty()) {
                    EntityChannelSpark spark = queue.remove();
                    if (spark.isMain()) {
                        if (main == null || ORDER.compare(spark, main) < 0) main = spark;
                    } else if (spark.bound) targets.add(spark);
                    enqueueNearby(spark, buckets, queue);
                }
                if (main == null) continue;
                targets.sort(ORDER);
                for (EntityChannelSpark target : targets) desired.put(nodes.get(target), nodes.get(main));
            }
            reconnect(desired);
        }

        private static ChunkCoordinates bucket(EntityChannelSpark spark) {
            int size = BotaniaApplie.radius;
            return new ChunkCoordinates(
                Math.floorDiv(spark.x(), size),
                Math.floorDiv(spark.y(), size),
                Math.floorDiv(spark.z(), size));
        }

        private static void enqueueNearby(EntityChannelSpark spark,
            Map<ChunkCoordinates, Set<EntityChannelSpark>> buckets, ArrayDeque<EntityChannelSpark> queue) {
            ChunkCoordinates center = bucket(spark);
            for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) {
                var key = new ChunkCoordinates(center.posX + x, center.posY + y, center.posZ + z);
                Set<EntityChannelSpark> candidates = buckets.get(key);
                if (candidates == null) continue;
                candidates.removeIf(other -> {
                    if (!near(spark, other)) return false;
                    queue.add(other);
                    return true;
                });
            }
        }

        private void reconnect(Map<IGridNode, IGridNode> desired) {
            Map<IGridNode, EnumSet<ForgeDirection>> faces = new IdentityHashMap<>();
            Map<IGridNode, int[]> loads = new IdentityHashMap<>();
            bridges.values()
                .removeIf(bridge -> {
                    if (desired.get(bridge.target) == bridge.controller && bridge.live()
                        && faces.computeIfAbsent(bridge.controller, ChannelSparkNetwork::freeFaces)
                            .contains(bridge.face)) {
                        desired.remove(bridge.target);
                        loads.computeIfAbsent(bridge.controller, key -> new int[6])[bridge.face.ordinal()]++;
                        return false;
                    }
                    bridge.close();
                    return true;
                });
            desired.forEach((node, controller) -> {
                var grid = node.getGrid();
                if (grid == null || controller.getGrid() == null || grid == controller.getGrid()) return;
                for (Class<? extends IGridHost> type : grid.getMachinesClasses()) {
                    if (TileController.class.isAssignableFrom(type) && !grid.getMachines(type)
                        .isEmpty()) return;
                }
                int[] usage = loads.computeIfAbsent(controller, key -> new int[6]);
                ForgeDirection face = null;
                for (ForgeDirection next : faces.computeIfAbsent(controller, ChannelSparkNetwork::freeFaces)) {
                    if (face == null || usage[next.ordinal()] < usage[face.ordinal()]) face = next;
                }
                if (face == null) return;
                SparkBridge bridge = new SparkBridge(controller, node, face);
                if (bridge.connect()) {
                    bridges.put(node, bridge);
                    usage[face.ordinal()]++;
                }
            });
        }
    }
}
