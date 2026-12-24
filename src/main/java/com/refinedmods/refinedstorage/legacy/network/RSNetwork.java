package com.refinedmods.refinedstorage.legacy.network;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import com.refinedmods.refinedstorage.api.network.impl.storage.StorageNetworkComponentImpl;
import com.refinedmods.refinedstorage.api.network.storage.StorageNetworkComponent;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceListImpl;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.relay.RSRelay;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;

/**
 * One server-side component. Its storage and listeners survive cable edits on the controller's side of a split.
 * No mutable network IDs or block-entity references are persisted.
 */
public final class RSNetwork {

    private final StorageNetworkComponent storage = new StorageNetworkComponentImpl(MutableResourceListImpl.create());
    private final NetworkPower power = new NetworkPower();
    private List<RSNode> nodes = Collections.emptyList();
    private List<RSNode> controllers = Collections.emptyList();
    private List<RSNode> autocrafters = Collections.emptyList();
    private List<RSNode> managers = Collections.emptyList();
    private List<RSNode> transmitters = Collections.emptyList();
    private List<RSNode> relays = Collections.emptyList();
    private long revision;
    private long topologyRevision;
    private long baseUsage;
    private long usage;
    private boolean powered;
    private boolean rebuilding;
    private boolean relink;
    private boolean supplyChanged;

    RSNetwork() {
        storage.addListener(change -> revision++);
    }

    public StorageNetworkComponent storage() {
        return storage;
    }

    public Collection<RSNode> nodes() {
        return nodes;
    }

    public Collection<RSNode> autocrafters() {
        return autocrafters;
    }

    /** Access checks also need to see unpowered and redstone-disabled managers. */
    public Collection<RSNode> securityManagers() {
        return managers;
    }

    public Collection<RSNode> wirelessTransmitters() {
        return transmitters;
    }

    public Collection<RSNode> relays() {
        return relays;
    }

    public RSNode controller() {
        return controllers.isEmpty() ? null : controllers.get(0);
    }

    public Collection<RSNode> controllers() {
        return controllers;
    }

    public int controllerCount() {
        return controllers.size();
    }

    public boolean online() {
        return powered && !rebuilding;
    }

    public long revision() {
        return revision;
    }

    public long topologyRevision() {
        return topologyRevision;
    }

    public long usage() {
        return usage;
    }

    public long energy() {
        return power.stored();
    }

    public long capacity() {
        return power.capacity();
    }

    private static long add(long value, long delta) {
        return delta > Long.MAX_VALUE - value ? Long.MAX_VALUE : value + delta;
    }

    void invalidate() {
        rebuilding = true;
        RSRelay.invalidateCrafting();
    }

    void relinkPower() {
        relink = true;
    }

    void changed(long costDelta) {
        baseUsage += costDelta;
        topologyRevision++;
    }

    void assign(List<RSNode> members, long cost) {
        rebuilding = false;
        nodes = Collections.unmodifiableList(members);
        baseUsage = cost;
        topologyRevision++;
        List<RSNode> supplies = new ArrayList<>();
        List<RSNode> crafting = new ArrayList<>();
        List<RSNode> security = new ArrayList<>();
        List<RSNode> wireless = new ArrayList<>();
        List<RSNode> bridges = new ArrayList<>();
        for (RSNode node : members) {
            node.network = this;
            if (RSContent.isController(node.id)) {
                supplies.add(node);
            } else if (node.is("autocrafter")) {
                crafting.add(node);
            } else if (node.is("security_manager")) {
                security.add(node);
            } else if (node.is("wireless_transmitter")) {
                wireless.add(node);
            } else if (node.is("relay")) {
                bridges.add(node);
            }
        }
        controllers = Collections.unmodifiableList(supplies);
        power.assign(controllers);
        autocrafters = Collections.unmodifiableList(crafting);
        managers = Collections.unmodifiableList(security);
        transmitters = Collections.unmodifiableList(wireless);
        relays = Collections.unmodifiableList(bridges);
        if (members.isEmpty()) {
            powered = false;
            usage = 0;
        }
        RSAccess.assigned(this);
    }

    /** Called in relay source-first order. Only rebuild the provider sets when a route changes. */
    boolean power() {
        boolean wasPowered = powered;
        List<RSNetwork> inputs = RSRelay.energyInputs(this);
        for (RSNetwork input : inputs) relink |= input.supplyChanged;
        supplyChanged = relink;
        if (relink) {
            power.reset();
            for (RSNetwork input : inputs) {
                if (input.online()) power.borrow(input.power);
            }
            relink = false;
        }
        usage = add(baseUsage, RSRelay.overhead(this));
        powered = power.debit(usage);
        if (powered != wasPowered) {
            topologyRevision++;
            supplyChanged = true;
        }
        return powered != wasPowered;
    }
}
