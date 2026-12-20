package com.refinedmods.refinedstorage.api.network;

import com.refinedmods.refinedstorage.api.network.node.container.NetworkNodeContainer;

import java.util.List;
import java.util.Set;

public interface ConnectionProvider {
    Connections findConnections(NetworkNodeContainer pivot, Set<NetworkNodeContainer> existingConnections);

    List<NetworkNodeContainer> sortDeterministically(Set<NetworkNodeContainer> containers);
}
