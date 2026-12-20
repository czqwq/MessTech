package com.refinedmods.refinedstorage.api.network.impl.node.iface.externalstorage;

import org.jetbrains.annotations.Nullable;

import com.refinedmods.refinedstorage.api.network.impl.node.iface.InterfaceNetworkNode;
import com.refinedmods.refinedstorage.api.storage.external.ExternalStorageProvider;

public interface InterfaceExternalStorageProvider extends ExternalStorageProvider {

    @Nullable
    InterfaceNetworkNode getInterface();
}
