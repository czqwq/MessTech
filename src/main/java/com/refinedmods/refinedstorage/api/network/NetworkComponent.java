package com.refinedmods.refinedstorage.api.network;

import java.util.Set;

import com.refinedmods.refinedstorage.api.network.node.container.NetworkNodeContainer;

public interface NetworkComponent {

    default void onContainerAdded(final NetworkNodeContainer container) {}

    default void onContainerRemoved(final NetworkNodeContainer container) {}

    default void onNetworkRemoved() {}

    default void onNetworkSplit(final Set<Network> networks) {}

    default void onNetworkMergedWith(final Network newMainNetwork) {}
}
