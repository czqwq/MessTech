package com.refinedmods.refinedstorage.legacy.network;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.refinedmods.refinedstorage.api.network.energy.EnergyProvider;
import com.refinedmods.refinedstorage.api.network.impl.energy.EnergyNetworkComponentImpl;
import com.refinedmods.refinedstorage.api.network.impl.node.AbstractNetworkNode;
import com.refinedmods.refinedstorage.api.network.node.NetworkNode;
import com.refinedmods.refinedstorage.api.network.node.container.NetworkNodeContainer;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;

/** Binds the upstream energy component to the persistent charge in Forge controller tiles. */
final class NetworkPower {

    private final List<Source> local = new ArrayList<>();
    private final Set<Source> sources = new LinkedHashSet<>();
    private EnergyNetworkComponentImpl energy = new EnergyNetworkComponentImpl();

    void assign(List<RSNode> controllers) {
        local.clear();
        for (RSNode node : controllers) local.add(new Source(node));
        reset();
    }

    void reset() {
        sources.clear();
        energy = new EnergyNetworkComponentImpl();
        for (Source source : local) {
            if (source.controller.enabled()) add(source);
        }
    }

    void borrow(NetworkPower parent) {
        for (Source source : parent.sources) add(source);
    }

    private void add(Source source) {
        // A diamond of relays can present the same controller on both incoming routes. Keep exactly
        // one reference, preserving the local-then-remote order used by the upstream component.
        if (sources.add(source)) energy.onContainerAdded(source);
    }

    long stored() {
        return energy.getStored();
    }

    long capacity() {
        return energy.getCapacity();
    }

    boolean debit(long usage) {
        if (!RSEnergy.required()) return true;
        // A secondary network that cannot cover a whole tick must leave its upstream's charge intact.
        return !sources.isEmpty() && energy.getStored() >= usage && energy.extract(usage) == usage;
    }

    private static final class Source extends AbstractNetworkNode implements EnergyProvider, NetworkNodeContainer {

        private final RSNode controller;

        Source(RSNode controller) {
            this.controller = controller;
        }

        @Override
        public NetworkNode getNode() {
            return this;
        }

        @Override
        public long getStored() {
            return RSEnergy.energy(controller);
        }

        @Override
        public long getCapacity() {
            return RSEnergy.capacity(controller);
        }

        @Override
        public long extract(long amount) {
            long payment = Math.min(amount, getStored());
            return RSEnergy.consume(controller, payment) ? payment : 0;
        }

        @Override
        public long getEnergyUsage() {
            return 0;
        }
    }
}
