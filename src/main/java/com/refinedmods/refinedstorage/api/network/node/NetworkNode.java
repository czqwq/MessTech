package com.refinedmods.refinedstorage.api.network.node;

import org.jetbrains.annotations.Nullable;

import com.refinedmods.refinedstorage.api.network.Network;

public interface NetworkNode {

    @Nullable
    Network getNetwork();

    void setNetwork(@Nullable Network network);
}
