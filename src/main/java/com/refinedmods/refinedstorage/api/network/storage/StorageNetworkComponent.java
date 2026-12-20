package com.refinedmods.refinedstorage.api.network.storage;

import java.util.List;

import com.refinedmods.refinedstorage.api.network.NetworkComponent;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.Storage;
import com.refinedmods.refinedstorage.api.storage.TrackedResourceAmount;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;

public interface StorageNetworkComponent extends NetworkComponent, RootStorage {

    List<TrackedResourceAmount> getResources(Class<? extends Actor> actorType);

    boolean contains(Storage storage);
}
