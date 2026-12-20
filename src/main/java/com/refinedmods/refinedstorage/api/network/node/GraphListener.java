package com.refinedmods.refinedstorage.api.network.node;

import com.refinedmods.refinedstorage.api.network.node.container.NetworkNodeContainer;

public interface GraphListener {

    void onContainerAdded(NetworkNodeContainer container);

    void onContainerRemoved(NetworkNodeContainer container);
}
