package com.refinedmods.refinedstorage.legacy.external;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

import net.minecraft.tileentity.TileEntity;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.Storage;
import com.refinedmods.refinedstorage.api.storage.composite.PriorityProvider;
import com.refinedmods.refinedstorage.api.storage.external.ExternalStorage;
import com.refinedmods.refinedstorage.api.storage.tracked.TrackedResource;
import com.refinedmods.refinedstorage.api.storage.tracked.TrackedStorage;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.network.RSNetwork;
import com.refinedmods.refinedstorage.legacy.storage.RSPlayerActor;

/** Loaded, server-thread-only Forge storage connections. All quantities are items or mB. */
public final class RSExternal {

    private static final Map<RSNode, Mounted> MOUNTS = new IdentityHashMap<>();
    private static final Map<TileEntity, Group> GROUPS = new IdentityHashMap<>();

    private RSExternal() {}

    /** A mounted interface must not restock itself through another mounted interface. */
    public static boolean exposed(RSNode node) {
        return GROUPS.containsKey(node);
    }

    /** A live, uncached sided view for automation, without the requesting machine's filters. */
    public static Storage adjacent(RSNode requester) {
        return ForgeStorage.resolve(requester, null);
    }

    /** Visit exact extractable keys until a transfer succeeds. High-speed importers can stop at the first slot. */
    public static boolean importOne(Storage adjacent, Predicate<RSKey> attempt) {
        return adjacent instanceof ForgeStorage view && view.importOne(attempt);
    }

    /** Physical stock for regulators, including slots which can only receive resources. */
    public static long count(RSNode requester, RSKey key, boolean fuzzy) {
        ForgeStorage target = ForgeStorage.resolve(requester, null);
        return target == null || key == null ? 0 : target.count(key, fuzzy);
    }

    /** Disconnected machines must not release an autocrafter's empty-inventory lock. */
    public static boolean empty(RSNode requester) {
        ForgeStorage target = ForgeStorage.resolve(requester, null);
        return target != null && target.empty();
    }

    public static boolean canInsertAll(RSNode requester, Collection<ResourceAmount> resources) {
        ForgeStorage target = ForgeStorage.resolve(requester, null);
        return target != null && target.canInsertAll(resources);
    }

    /** Last detected quantities for the device screen, independent of the GUI's refresh rate. */
    public static long stored(RSNode node, boolean fluids) {
        Mounted source = MOUNTS.get(node);
        if (source == null) return 0;
        return fluids ? source.view.fluidCount : source.view.itemCount;
    }

    public static void mount(RSNetwork network, RSNode node) {
        Mounted existing = MOUNTS.get(node);
        if (existing != null) unmount(existing.view.network, node);
        if (!node.is("external_storage") || !node.online() || network == null || node.network != network) return;
        ForgeStorage view = ForgeStorage.resolve(node, network);
        if (view == null) return;
        Group group = GROUPS.computeIfAbsent(view.primary, ignored -> new Group());
        Mounted source = new Mounted(view, group, new PlayerHistory(node));
        MOUNTS.put(node, source);
        group.sources.add(source);
        network.storage()
            .addSource(source);
        source.detectChanges();
    }

    public static void unmount(RSNetwork network, RSNode node) {
        Mounted source = MOUNTS.get(node);
        if (source == null || source.view.network != network) return;
        MOUNTS.remove(node);
        Group group = source.group;
        group.sources.remove(source);
        // The upstream source still has its last snapshot, even after the chunk/target is gone.
        network.storage()
            .removeSource(source);
        if (group.sources.isEmpty()) GROUPS.remove(source.view.primary);
        else group.refresh();
    }

    public static void tick(RSNode node) {
        Mounted source = MOUNTS.get(node);
        if (source == null || !source.view.current()) {
            mount(node.network, node);
            return;
        }
        if (source.revision != node.revision) {
            source.revision = node.revision;
            source.view.network.storage()
                .sortSources();
            source.detectChanges();
        } else if (source.group.sources.get(0) == source) {
            source.group.tick();
        }
    }

    public static void clear() {
        for (Mounted source : new ArrayList<>(MOUNTS.values())) unmount(source.view.network, source.view.node);
        GROUPS.clear();
    }

    static void refresh(TileEntity primary) {
        Group group = GROUPS.get(primary);
        if (group != null) group.refresh();
    }

    /**
     * Overlapping connections must not report or simulate the same slot twice. Give each accessible slot to the
     * highest-priority eligible connection for the operation. Ties use the same insertion order as RS's stable sort.
     * Separate networks can see the same external inventory but each one counts it just once.
     */
    static List<ForgeStorage> preferred(ForgeStorage view, RSKey inserting) {
        if (view.network == null) return Collections.emptyList();
        Mounted self = MOUNTS.get(view.node);
        if (self == null || self.group.sources.size() == 1) return Collections.emptyList();
        List<ForgeStorage> preferred = new ArrayList<>();
        boolean earlier = true;
        for (Mounted source : self.group.sources) {
            ForgeStorage other = source.view;
            if (source == self) {
                earlier = false;
                continue;
            }
            if (other.network != view.network || !other.current()) continue;
            int order;
            if (inserting != null) {
                if (!other.permitsInsertion(inserting)) continue;
                order = Integer.compare(source.getInsertPriority(), self.getInsertPriority());
            } else {
                if (!other.canView()) continue;
                order = Boolean.compare(other.permitsExtraction(), view.permitsExtraction());
                if (order == 0) order = Integer.compare(source.getExtractPriority(), self.getExtractPriority());
            }
            if (order > 0 || (order == 0 && earlier)) preferred.add(other);
        }
        return preferred;
    }

    /** One refresh schedule per actual target. Intervals follow upstream ExternalStorageWorkRate. */
    private static final class Group {

        private static final int[] INTERVALS = { 40, 30, 20, 10, 5 };
        private final List<Mounted> sources = new ArrayList<>();
        private int rate = 2;
        private int ticks;
        private int revision;
        private boolean polling;

        private void tick() {
            // Colossal Chests expose a revision counter. Keep polling too, since changing a port filter
            // need not modify the core inventory.
            if (++ticks < INTERVALS[rate] && revision == sources.get(0).view.storageRevision()) return;
            ticks = 0;
            rate = refresh() ? Math.min(rate + 1, INTERVALS.length - 1) : Math.max(rate - 1, 0);
        }

        private boolean refresh() {
            // A reentrant provider returns an empty result under the guard, which is not an empty inventory.
            if (polling || sources.isEmpty() || sources.get(0).view.busy()) return false;
            polling = true;
            try {
                revision = sources.get(0).view.storageRevision();
                boolean changed = false;
                for (Mounted source : new ArrayList<>(sources)) {
                    if (MOUNTS.get(source.view.node) == source) changed |= source.sample();
                }
                return changed;
            } finally {
                polling = false;
            }
        }
    }

    /** ExternalStorage owns the cache and applies deltas to its parent, including after executed transfers. */
    private static final class Mounted extends ExternalStorage implements PriorityProvider, TrackedStorage {

        private final ForgeStorage view;
        private final Group group;
        private final PlayerHistory history;
        private long revision;

        private Mounted(ForgeStorage view, Group group, PlayerHistory history) {
            super(view, history);
            this.view = view;
            this.group = group;
            this.history = history;
            revision = view.node.revision;
        }

        @Override
        public int getInsertPriority() {
            return view.node.priority;
        }

        @Override
        public int getExtractPriority() {
            return view.node.config.hasKey("extractPriority") ? view.node.config.getInteger("extractPriority")
                : view.node.priority;
        }

        @Override
        public boolean detectChanges() {
            return group.refresh();
        }

        private boolean sample() {
            boolean changed = super.detectChanges();
            if (history.needsSync(changed)) history.sync(getAll());
            return changed;
        }

        @Override
        public Optional<TrackedResource> findTrackedResourceByActorType(ResourceKey key, Class<? extends Actor> type) {
            return type == RSPlayerActor.class ? history.get(key) : Optional.empty();
        }
    }
}
