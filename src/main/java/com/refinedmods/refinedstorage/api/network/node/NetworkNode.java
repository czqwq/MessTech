package com.refinedmods.refinedstorage.api.network.node;

import com.refinedmods.refinedstorage.api.network.Network;

import org.jetbrains.annotations.Nullable;

public interface NetworkNode {
    @Nullable
    Network getNetwork();

    void setNetwork(@Nullable Network network);
}
