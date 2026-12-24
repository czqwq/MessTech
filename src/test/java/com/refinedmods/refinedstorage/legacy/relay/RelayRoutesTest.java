package com.refinedmods.refinedstorage.legacy.relay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.network.impl.storage.StorageNetworkComponentImpl;
import com.refinedmods.refinedstorage.api.network.storage.StorageNetworkComponent;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceListImpl;
import com.refinedmods.refinedstorage.api.storage.AccessMode;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.StorageImpl;
import com.refinedmods.refinedstorage.api.storage.limited.LimitedStorageImpl;
import com.refinedmods.refinedstorage.legacy.relay.RelayStorage.Route;

public class RelayRoutesTest {

    private enum Key implements ResourceKey {
        IRON,
        WATER
    }

    private final RelayRoutes.Mounts mounts = new RelayRoutes.Mounts();

    private static StorageNetworkComponent network(long iron) {
        StorageNetworkComponent result = new StorageNetworkComponentImpl(MutableResourceListImpl.create());
        if (iron > 0) {
            result.addSource(new StorageImpl());
            result.insert(Key.IRON, iron, Action.EXECUTE, Actor.EMPTY);
        }
        return result;
    }

    private static Route link(StorageNetworkComponent input, StorageNetworkComponent output) {
        return new Route(input, output, 0, 0, AccessMode.INSERT_EXTRACT, key -> true);
    }

    @Test
    public void parallelAccessModesShareStockAndHonorEachOperation() {
        StorageNetworkComponent source = network(0);
        StorageNetworkComponent sink = network(0);
        source.addSource(new LimitedStorageImpl(10));
        source.insert(Key.IRON, 7, Action.EXECUTE, Actor.EMPTY);
        Route insert = new Route(source, sink, 2, -2, AccessMode.INSERT, key -> true);
        Route extract = new Route(source, sink, -2, 2, AccessMode.EXTRACT, key -> true);
        mounts.reconcile(Arrays.asList(insert, extract));
        assertEquals(7, sink.get(Key.IRON));
        assertEquals(7, sink.getStored());
        assertEquals(3, sink.insert(Key.IRON, 6, Action.SIMULATE, Actor.EMPTY));
        assertEquals(7, sink.extract(Key.IRON, 99, Action.SIMULATE, Actor.EMPTY));
        assertEquals(3, sink.insert(Key.IRON, 6, Action.EXECUTE, Actor.EMPTY));
        assertEquals(10, source.get(Key.IRON));
        assertEquals(10, sink.get(Key.IRON));
        assertEquals(4, sink.extract(Key.IRON, 4, Action.EXECUTE, Actor.EMPTY));
        assertEquals(6, sink.get(Key.IRON));
        mounts.reconcile(Collections.singletonList(insert));
        assertEquals(6, sink.get(Key.IRON));
        assertEquals(0, sink.extract(Key.IRON, 99, Action.EXECUTE, Actor.EMPTY));
        mounts.reconcile(Collections.singletonList(extract));
        assertEquals(0, sink.insert(Key.IRON, 99, Action.EXECUTE, Actor.EMPTY));
        mounts.reconcile(Arrays.asList(link(source, sink), link(source, sink)));
        assertEquals(4, sink.insert(Key.IRON, 99, Action.SIMULATE, Actor.EMPTY));
        assertEquals(6, sink.extract(Key.IRON, 99, Action.SIMULATE, Actor.EMPTY));
        mounts.clear();
        assertEquals(6, source.get(Key.IRON));
        assertTrue(
            sink.getAll()
                .isEmpty());
    }

    @Test
    public void staleRouteCannotTransferOrShadowLiveSiblingBeforeReconciliation() {
        StorageNetworkComponent source = network(9);
        StorageNetworkComponent sink = network(0);
        AtomicInteger grants = new AtomicInteger(1);
        Route gated = new Route(
            source,
            sink,
            10,
            10,
            AccessMode.INSERT_EXTRACT,
            key -> true,
            inserting -> grants.get() > 0);
        mounts.reconcile(Collections.singletonList(gated));
        assertEquals(9, sink.extract(Key.IRON, 10, Action.SIMULATE, Actor.EMPTY));
        grants.set(0);
        assertEquals(0, sink.extract(Key.IRON, 10, Action.EXECUTE, Actor.EMPTY));
        assertEquals(0, sink.insert(Key.IRON, 2, Action.EXECUTE, Actor.EMPTY));
        assertEquals(9, source.get(Key.IRON));
        mounts.reconcile(Arrays.asList(gated, link(source, sink)));
        assertEquals(9, sink.get(Key.IRON));
        assertEquals(9, sink.extract(Key.IRON, 10, Action.SIMULATE, Actor.EMPTY));
        assertEquals(2, sink.insert(Key.IRON, 2, Action.EXECUTE, Actor.EMPTY));
        assertEquals(11, sink.extract(Key.IRON, 20, Action.EXECUTE, Actor.EMPTY));
        assertEquals(0, source.get(Key.IRON));
        assertEquals(0, sink.get(Key.IRON));
        mounts.clear();
    }

    @Test
    public void diamondPreservesPrivateDisksAndVisitsSharedDiskOnce() {
        StorageNetworkComponent a = network(10);
        StorageNetworkComponent b = network(2);
        StorageNetworkComponent c = network(3);
        StorageNetworkComponent d = network(4);
        mounts.reconcile(Arrays.asList(link(a, b), link(a, c), link(b, d), link(c, d)));
        assertEquals(12, b.get(Key.IRON));
        assertEquals(13, c.get(Key.IRON));
        assertEquals(19, d.get(Key.IRON));
        assertEquals(19, d.getStored());
        assertEquals(19, d.extract(Key.IRON, 99, Action.SIMULATE, Actor.EMPTY));
        assertEquals(19, d.extract(Key.IRON, 99, Action.EXECUTE, Actor.EMPTY));
        assertEquals(0, a.get(Key.IRON));
        assertEquals(0, b.get(Key.IRON));
        assertEquals(0, c.get(Key.IRON));
        assertEquals(0, d.get(Key.IRON));
        a.insert(Key.IRON, 7, Action.EXECUTE, Actor.EMPTY);
        c.insert(Key.IRON, 1, Action.EXECUTE, Actor.EMPTY);
        assertEquals(8, d.get(Key.IRON));
        mounts.clear();
        assertEquals(7, a.get(Key.IRON));
        assertEquals(0, b.get(Key.IRON));
        assertEquals(1, c.get(Key.IRON));
        assertEquals(0, d.get(Key.IRON));
    }

    @Test
    public void filteredBranchDoesNotShadowAnotherPath() {
        StorageNetworkComponent a = network(10);
        StorageNetworkComponent b = network(0);
        StorageNetworkComponent c = network(0);
        StorageNetworkComponent d = network(0);
        a.insert(Key.WATER, 1000, Action.EXECUTE, Actor.EMPTY);
        Route iron = new Route(a, b, 0, 0, AccessMode.INSERT_EXTRACT, key -> key == Key.IRON);
        Route water = new Route(a, c, 0, 0, AccessMode.INSERT_EXTRACT, key -> key == Key.WATER);
        mounts.reconcile(Arrays.asList(iron, water, link(b, d), link(c, d)));
        assertEquals(10, d.get(Key.IRON));
        assertEquals(1000, d.get(Key.WATER));
        assertEquals(1000, d.extract(Key.WATER, 2000, Action.SIMULATE, Actor.EMPTY));
        assertEquals(200, d.extract(Key.WATER, 200, Action.EXECUTE, Actor.EMPTY));
        assertEquals(800, a.get(Key.WATER));
        assertEquals(800, d.get(Key.WATER));
        mounts.reconcile(Arrays.asList(iron, link(b, d), link(c, d)));
        assertEquals(10, d.get(Key.IRON));
        assertEquals(0, d.get(Key.WATER));
        assertEquals(0, d.insert(Key.WATER, 1000, Action.EXECUTE, Actor.EMPTY));
        mounts.reconcile(Arrays.asList(link(a, b), water, link(b, d), link(c, d)));
        assertEquals(800, d.get(Key.WATER));
        mounts.release(a);
        assertTrue(
            d.getAll()
                .isEmpty());
        assertEquals(800, a.get(Key.WATER));
    }

    @Test
    public void saturationDoesNotLeavePhantomStockAfterHiddenLocalChange() {
        StorageNetworkComponent a = network(Long.MAX_VALUE);
        StorageNetworkComponent b = network(0);
        StorageNetworkComponent c = network(3);
        StorageNetworkComponent d = network(0);
        mounts.reconcile(Arrays.asList(link(a, b), link(a, c), link(b, d), link(c, d)));
        assertEquals(Long.MAX_VALUE, d.get(Key.IRON));
        assertEquals(1, c.extract(Key.IRON, 1, Action.EXECUTE, Actor.EMPTY));
        assertEquals(Long.MAX_VALUE, c.get(Key.IRON));
        assertEquals(Long.MAX_VALUE, a.extract(Key.IRON, Long.MAX_VALUE, Action.EXECUTE, Actor.EMPTY));
        assertEquals(2, c.get(Key.IRON));
        assertEquals(2, d.get(Key.IRON));
        assertEquals(2, d.getStored());
        mounts.clear();
        assertTrue(
            d.getAll()
                .isEmpty());
    }

    @Test
    public void unchangedAndUnrelatedGroupsAreNotRemounted() {
        StorageNetworkComponent a = network(10);
        StorageNetworkComponent b = network(0);
        StorageNetworkComponent c = network(11);
        StorageNetworkComponent d = network(0);
        Route first = link(a, b);
        Route second = link(c, d);
        List<Route> both = Arrays.asList(first, second);
        mounts.reconcile(both);
        AtomicInteger events = new AtomicInteger();
        d.addListener(change -> events.incrementAndGet());
        mounts.reconcile(both);
        mounts.release(a);
        mounts.reconcile(Collections.singletonList(second));
        assertTrue(
            b.getAll()
                .isEmpty());
        assertEquals(11, d.get(Key.IRON));
        assertEquals(0, events.get());
        c.insert(Key.IRON, 2, Action.EXECUTE, Actor.EMPTY);
        assertEquals(13, d.get(Key.IRON));
        assertEquals(1, events.get());
        mounts.clear();
        assertEquals(2, events.get());
        assertTrue(
            d.getAll()
                .isEmpty());
    }
}
