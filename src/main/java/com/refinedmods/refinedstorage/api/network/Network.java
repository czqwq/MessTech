package com.refinedmods.refinedstorage.api.network;

import java.util.Set;

import com.refinedmods.refinedstorage.api.core.component.ComponentAccessor;
import com.refinedmods.refinedstorage.api.network.node.container.NetworkNodeContainer;

public interface Network extends ComponentAccessor<NetworkComponent> {

    void addContainer(NetworkNodeContainer container);

    void removeContainer(NetworkNodeContainer container);

    void remove();

    void split(Set<Network> networks);

    void merge(Network network);
}
