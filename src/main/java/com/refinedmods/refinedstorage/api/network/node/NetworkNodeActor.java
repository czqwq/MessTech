package com.refinedmods.refinedstorage.api.network.node;

import com.refinedmods.refinedstorage.api.storage.Actor;

public record NetworkNodeActor(NetworkNode networkNode) implements Actor {

    @Override
    public String getName() {
        return networkNode.getClass()
            .getName();
    }
}
