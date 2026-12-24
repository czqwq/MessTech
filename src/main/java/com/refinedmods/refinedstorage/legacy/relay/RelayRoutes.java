package com.refinedmods.refinedstorage.legacy.relay;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceCount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.composite.CompositeAwareChild;
import com.refinedmods.refinedstorage.api.storage.composite.CompositeAwareChild.Amount;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.relay.RelayStorage.Route;

/**
 * A relay can be reachable by several paths. For a given key and operation, only the first eligible path to
 * each upstream inventory may count it. A branch's own local disks must still be counted on a second path.
 */
final class RelayRoutes {

    /** Independent groups can be rewired without enumerating the disks of unrelated networks. */
    static final class Mounts {

        private final Map<RootStorage, RelayRoutes> groups = new HashMap<>();

        void reconcile(List<Route> wanted) {
            List<RelayRoutes> additions = new ArrayList<>();
            Set<RelayRoutes> obsolete = new HashSet<>(groups.values());
            for (List<Route> group : partition(wanted)) {
                RelayRoutes previous = groups.get(
                    group.get(0)
                        .input());
                if (previous != null && previous.ordered.equals(group)) obsolete.remove(previous);
                else additions.add(new RelayRoutes(group));
            }
            // Even a temporary cycle during a direction change would corrupt the parent stock caches.
            obsolete.forEach(this::remove);
            for (RelayRoutes routes : additions) {
                routes.attach();
                for (Route route : routes.ordered) {
                    groups.put(route.input(), routes);
                    groups.put(route.output(), routes);
                }
            }
        }

        private static List<List<Route>> partition(List<Route> routes) {
            Map<RootStorage, List<RootStorage>> neighbors = new HashMap<>();
            for (Route route : routes) {
                neighbors.computeIfAbsent(route.input(), ignored -> new ArrayList<>())
                    .add(route.output());
                neighbors.computeIfAbsent(route.output(), ignored -> new ArrayList<>())
                    .add(route.input());
            }
            Map<RootStorage, List<Route>> components = new HashMap<>();
            List<List<Route>> result = new ArrayList<>();
            Deque<RootStorage> pending = new ArrayDeque<>();
            for (Route route : routes) {
                List<Route> group = components.get(route.input());
                if (group == null) {
                    group = new ArrayList<>();
                    result.add(group);
                    pending.add(route.input());
                    while (!pending.isEmpty()) {
                        RootStorage next = pending.remove();
                        if (components.putIfAbsent(next, group) == null) pending.addAll(neighbors.get(next));
                    }
                }
                group.add(route);
            }
            return result;
        }

        void release(RootStorage storage) {
            RelayRoutes routes = groups.get(storage);
            if (routes != null) remove(routes);
        }

        private void remove(RelayRoutes routes) {
            for (Route route : routes.ordered) {
                groups.remove(route.input());
                groups.remove(route.output());
            }
            routes.detach();
        }

        void clear() {
            new HashSet<>(groups.values()).forEach(RelayRoutes::detach);
            groups.clear();
        }

    }

    private enum Operation {

        INSERT,
        EXTRACT;

        boolean accepts(Route route, ResourceKey key) {
            if (this == INSERT && route.access()
                .isExtractOnly()) return false;
            if (this == EXTRACT && route.access()
                .isInsertOnly()) return false;
            return route.permit()
                .allows(this == INSERT)
                && route.visible()
                    .test(key);
        }
    }

    private record Delta(RelayStorage bridge, ResourceKey key, long change) {}

    private record Transfer(RootStorage target, ResourceKey key, Operation operation, Set<RootStorage> skip) {}

    private final List<Route> ordered;
    private final List<RelayStorage> mounts = new ArrayList<>();
    private final Map<RootStorage, List<Route>> insert = new HashMap<>();
    private final Map<RootStorage, List<Route>> extract = new HashMap<>();
    private final Map<RootStorage, List<RelayStorage>> active = new HashMap<>();
    private final Deque<Delta> changes = new ArrayDeque<>();
    private boolean delivering;
    private Transfer current;

    RelayRoutes(List<Route> ordered) {
        this.ordered = ordered;
        for (Route route : ordered) {
            insert.computeIfAbsent(route.output(), ignored -> new ArrayList<>())
                .add(route);
            extract.computeIfAbsent(route.output(), ignored -> new ArrayList<>())
                .add(route);
        }
        insert.values()
            .forEach(
                list -> list.sort(
                    Comparator.comparingInt(Route::insertPriority)
                        .reversed()));
        extract.values()
            .forEach(
                list -> list.sort(
                    Comparator.comparingInt(Route::extractPriority)
                        .reversed()));
    }

    private void attach() {
        // Keep equal-priority sources in a stable order. Attaching downstream first lets each listener
        // observe the input's own stock before upstream notifications start arriving.
        int end = ordered.size();
        while (end > 0) {
            int start = end - 1;
            while (start > 0 && ordered.get(start - 1)
                .output()
                == ordered.get(start)
                    .output())
                start--;
            for (int i = start; i < end; i++) mounts.add(new RelayStorage(ordered.get(i), this));
            end = start;
        }
    }

    private void detach() {
        // Undo the operation in the opposite order while all downstream listeners are still installed.
        for (int i = mounts.size() - 1; i >= 0; i--) mounts.get(i)
            .detach();
        mounts.clear();
    }

    boolean multiple(Route route) {
        return insert.get(route.output())
            .size() > 1;
    }

    void activate(RelayStorage bridge) {
        active.computeIfAbsent(bridge.route.output(), ignored -> new ArrayList<>())
            .add(bridge);
    }

    void deactivate(RelayStorage bridge) {
        List<RelayStorage> siblings = active.get(bridge.route.output());
        siblings.remove(bridge);
        if (siblings.isEmpty()) active.remove(bridge.route.output());
    }

    /**
     * Walk only the earlier sibling routes. With a single path no sets are allocated, and both simulation
     * and execution take the same decisions. An insert-only connection cannot shadow an extraction.
     */
    private Set<RootStorage> earlier(Route route, ResourceKey key, Operation operation) {
        Map<RootStorage, List<Route>> incoming = operation == Operation.INSERT ? insert : extract;
        List<Route> siblings = incoming.get(route.output());
        if (siblings.get(0) == route) return Collections.emptySet();
        Set<RootStorage> seen = new HashSet<>();
        Deque<RootStorage> queue = new ArrayDeque<>();
        for (Route previous : siblings) {
            if (previous == route) break;
            if (operation.accepts(previous, key)) queue.add(previous.input());
        }
        while (!queue.isEmpty()) {
            RootStorage next = queue.remove();
            if (!seen.add(next)) continue;
            for (Route upstream : incoming.getOrDefault(next, Collections.emptyList())) {
                if (operation.accepts(upstream, key)) queue.add(upstream.input());
            }
        }
        return seen;
    }

    Amount transfer(Route route, CompositeAwareChild delegate, boolean inserting, ResourceKey key, long amount,
        Action action, Actor actor) {
        Operation op = inserting ? Operation.INSERT : Operation.EXTRACT;
        // The tile can be removed or reconfigured between two transfers in the same server tick.
        // Do not touch the live source list during a callback. The next reconciliation removes stale mounts.
        if (!route.permit()
            .allows(inserting)) return Amount.ZERO;
        Transfer previous = current;
        Set<RootStorage> skip = earlier(route, key, op);
        if (previous != null && previous.target == route.output()
            && previous.operation == op
            && previous.key.equals(key)) {
            if (skip.isEmpty()) skip = previous.skip;
            else skip.addAll(previous.skip);
        }
        if (skip.contains(route.input())) return Amount.ZERO;
        current = skip.isEmpty() ? null : new Transfer(route.input(), key, op, skip);
        try {
            return inserting ? delegate.compositeInsert(key, amount, action, actor)
                : delegate.compositeExtract(key, amount, action, actor);
        } finally {
            current = previous;
        }
    }

    void changed(RelayStorage bridge, ResourceKey key, long change) {
        changes.add(new Delta(bridge, key, change));
        if (delivering) return;
        // Deliver synchronously, but do not recursively grow the server stack with each relay hop.
        delivering = true;
        try {
            while (!changes.isEmpty()) {
                Delta delta = changes.remove();
                if (multiple(delta.bridge.route)) updateMerged(delta.bridge, delta.key);
                else delta.bridge.apply(delta.key, delta.change);
            }
        } finally {
            changes.clear();
            delivering = false;
        }
    }

    /** The first bridge attaches first and detaches last. It holds the single cache entry for the union. */
    private void updateMerged(RelayStorage bridge, ResourceKey key) {
        List<RelayStorage> siblings = active.get(bridge.route.output());
        RelayStorage owner = siblings == null ? bridge : siblings.get(0);
        long amount = siblings == null ? 0 : stock(siblings, key);
        owner.apply(key, amount - owner.contributed(key));
    }

    /**
     * At a merge, count the local stock of each reachable network once. Visit only edges that pass this
     * resource, even for insert-only routes. A saturated branch guarantees the whole union is saturated.
     * Recalculating the changed key (never all disks) also handles a hidden local stock change while a
     * shared branch was above Long.MAX_VALUE and no visible delta was emitted for it.
     */
    private long stock(List<RelayStorage> siblings, ResourceKey key) {
        Set<RootStorage> seen = new HashSet<>();
        Deque<RootStorage> pending = new ArrayDeque<>();
        for (RelayStorage sibling : siblings) {
            if (sibling.route.visible()
                .test(key)) pending.add(sibling.route.input());
        }
        long total = 0;
        while (!pending.isEmpty()) {
            RootStorage next = pending.remove();
            if (!seen.add(next)) continue;
            long local = next.get(key);
            if (local == Long.MAX_VALUE) return Long.MAX_VALUE;
            for (RelayStorage upstream : active.getOrDefault(next, Collections.emptyList())) {
                if (upstream.route.visible()
                    .test(key)) pending.add(upstream.route.input());
                local -= Math.min(local, upstream.contributed(key));
            }
            total = ResourceCount.saturatedSum(total, local);
        }
        return total;
    }
}
