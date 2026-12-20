package com.refinedmods.refinedstorage.legacy.relay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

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

public class RelayStorageTest {

    private enum Key implements ResourceKey {
        IRON,
        WATER
    }

    private final StorageNetworkComponent input = new StorageNetworkComponentImpl(MutableResourceListImpl.create());
    private final StorageNetworkComponent output = new StorageNetworkComponentImpl(MutableResourceListImpl.create());

    @Test
    public void directChangesAndRelayedTransfersUpdateOutputExactlyOnce() {
        input.addSource(new StorageImpl());
        input.insert(Key.IRON, 10, Action.EXECUTE, Actor.EMPTY);
        input.insert(Key.WATER, 1000, Action.EXECUTE, Actor.EMPTY);
        RelayStorage bridge = new RelayStorage(
            new RelayStorage.Route(input, output, 0, 0, AccessMode.INSERT_EXTRACT, key -> key == Key.IRON));
        assertEquals(10, output.get(Key.IRON));
        assertEquals(0, output.get(Key.WATER));
        assertEquals(0, output.insert(Key.WATER, 20, Action.EXECUTE, Actor.EMPTY));
        assertEquals(0, output.extract(Key.WATER, 20, Action.EXECUTE, Actor.EMPTY));
        assertEquals(10, output.extract(Key.IRON, 20, Action.SIMULATE, Actor.EMPTY));
        assertEquals(10, input.get(Key.IRON));
        assertEquals(10, output.get(Key.IRON));
        input.insert(Key.IRON, 5, Action.EXECUTE, Actor.EMPTY);
        assertEquals(15, output.get(Key.IRON));
        assertEquals(4, output.extract(Key.IRON, 4, Action.EXECUTE, Actor.EMPTY));
        assertEquals(11, input.get(Key.IRON));
        assertEquals(11, output.get(Key.IRON));
        output.insert(Key.IRON, 1, Action.EXECUTE, Actor.EMPTY);
        assertEquals(12, input.get(Key.IRON));
        assertEquals(12, output.get(Key.IRON));
        bridge.detach();
        input.insert(Key.IRON, 2, Action.EXECUTE, Actor.EMPTY);
        assertTrue(
            output.getAll()
                .isEmpty());
        assertEquals(14, input.get(Key.IRON));
    }

    @Test
    public void prioritiesAndOneWayAccessSurviveRemount() {
        input.addSource(new LimitedStorageImpl(10));
        StorageImpl local = new StorageImpl();
        output.addSource(local);
        RelayStorage insert = new RelayStorage(
            new RelayStorage.Route(input, output, 1, -1, AccessMode.INSERT, key -> true));
        assertEquals(12, output.insert(Key.IRON, 12, Action.EXECUTE, Actor.EMPTY));
        assertEquals(10, input.get(Key.IRON));
        assertEquals(2, local.getStored());
        assertEquals(2, output.extract(Key.IRON, 12, Action.EXECUTE, Actor.EMPTY));
        assertEquals(10, output.get(Key.IRON));
        insert.detach();
        assertTrue(
            output.getAll()
                .isEmpty());
        RelayStorage extract = new RelayStorage(
            new RelayStorage.Route(input, output, 1, 1, AccessMode.EXTRACT, key -> true));
        assertEquals(5, output.extract(Key.IRON, 5, Action.EXECUTE, Actor.EMPTY));
        assertEquals(3, output.insert(Key.IRON, 3, Action.EXECUTE, Actor.EMPTY));
        assertEquals(5, input.get(Key.IRON));
        assertEquals(3, local.getStored());
        assertEquals(2, output.extract(Key.IRON, 2, Action.EXECUTE, Actor.EMPTY));
        assertEquals(3, input.get(Key.IRON));
        assertEquals(3, local.getStored());
        extract.detach();
        assertEquals(3, output.get(Key.IRON));
    }

    @Test
    public void disconnectInTheMiddleDropsOnlyDelegatedStock() {
        StorageNetworkComponent tail = new StorageNetworkComponentImpl(MutableResourceListImpl.create());
        input.addSource(new StorageImpl());
        input.insert(Key.IRON, 70, Action.EXECUTE, Actor.EMPTY);
        output.addSource(new StorageImpl());
        output.insert(Key.IRON, 4, Action.EXECUTE, Actor.EMPTY);
        RelayStorage first = new RelayStorage(
            new RelayStorage.Route(input, output, 1, 1, AccessMode.INSERT_EXTRACT, key -> true));
        RelayStorage second = new RelayStorage(
            new RelayStorage.Route(output, tail, 0, 0, AccessMode.INSERT_EXTRACT, key -> true));
        assertEquals(74, tail.get(Key.IRON));
        tail.extract(Key.IRON, 10, Action.EXECUTE, Actor.EMPTY);
        assertEquals(60, input.get(Key.IRON));
        assertEquals(64, tail.get(Key.IRON));
        first.detach();
        assertEquals(4, tail.get(Key.IRON));
        second.detach();
        assertTrue(
            tail.getAll()
                .isEmpty());
        assertEquals(4, output.get(Key.IRON));
    }
}
