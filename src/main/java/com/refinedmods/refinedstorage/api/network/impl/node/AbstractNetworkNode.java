package com.refinedmods.refinedstorage.api.network.impl.node;

import org.jetbrains.annotations.Nullable;

import com.refinedmods.refinedstorage.api.network.Network;
import com.refinedmods.refinedstorage.api.network.energy.EnergyNetworkComponent;
import com.refinedmods.refinedstorage.api.network.node.NetworkNode;

public abstract class AbstractNetworkNode implements NetworkNode {

    @Nullable
    protected Network network;
    private boolean active;

    @Override
    @Nullable
    public Network getNetwork() {
        return network;
    }

    @Override
    public void setNetwork(@Nullable final Network network) {
        this.network = network;
    }

    public void setActive(final boolean active) {
        this.active = active;
        onActiveChanged(active);
    }

    public boolean isActive() {
        return active;
    }

    public void doWork() {
        if (network == null || !active) {
            return;
        }
        network.getComponent(EnergyNetworkComponent.class)
            .extract(getEnergyUsage());
    }

    protected void onActiveChanged(final boolean newActive) {}

    public abstract long getEnergyUsage();
}
