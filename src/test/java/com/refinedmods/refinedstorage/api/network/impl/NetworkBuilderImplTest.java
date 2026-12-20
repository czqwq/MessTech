package com.refinedmods.refinedstorage.api.network.impl;

import static com.refinedmods.refinedstorage.api.core.Action.EXECUTE;
import static com.refinedmods.refinedstorage.api.core.Action.SIMULATE;
import static com.refinedmods.refinedstorage.api.network.impl.node.security.SecurityDecisionProviderProxyNetworkNode.activeSecurityDecisionProvider;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.core.component.ComponentMapFactory;
import com.refinedmods.refinedstorage.api.network.ConnectionProvider;
import com.refinedmods.refinedstorage.api.network.Connections;
import com.refinedmods.refinedstorage.api.network.Network;
import com.refinedmods.refinedstorage.api.network.NetworkComponent;
import com.refinedmods.refinedstorage.api.network.energy.EnergyNetworkComponent;
import com.refinedmods.refinedstorage.api.network.impl.energy.EnergyNetworkComponentImpl;
import com.refinedmods.refinedstorage.api.network.impl.energy.EnergyStorageImpl;
import com.refinedmods.refinedstorage.api.network.impl.node.GraphNetworkComponentImpl;
import com.refinedmods.refinedstorage.api.network.impl.node.controller.ControllerEnergyState;
import com.refinedmods.refinedstorage.api.network.impl.node.controller.ControllerNetworkNode;
import com.refinedmods.refinedstorage.api.network.impl.node.security.SecurityDecisionProviderProxyNetworkNode;
import com.refinedmods.refinedstorage.api.network.impl.security.SecurityDecisionProviderImpl;
import com.refinedmods.refinedstorage.api.network.impl.security.SecurityNetworkComponentImpl;
import com.refinedmods.refinedstorage.api.network.node.GraphNetworkComponent;
import com.refinedmods.refinedstorage.api.network.node.container.NetworkNodeContainer;
import com.refinedmods.refinedstorage.api.network.security.Permission;
import com.refinedmods.refinedstorage.api.network.security.SecurityActor;
import com.refinedmods.refinedstorage.api.network.security.SecurityPolicy;

/** JUnit 4 adaptations of network split, merge, controller and security policy tests. */
public class NetworkBuilderImplTest {

    @Test
    public void splitsAndMergesControllerNetworksWithoutMovingOrDuplicatingEnergy() {
        ComponentMapFactory<NetworkComponent, Network> components = new ComponentMapFactory<>();
        components.addFactory(GraphNetworkComponent.class, GraphNetworkComponentImpl::new);
        components.addFactory(EnergyNetworkComponent.class, network -> new EnergyNetworkComponentImpl());
        NetworkBuilderImpl builder = new NetworkBuilderImpl(new NetworkFactory(components));
        ControllerNetworkNode a = controller(40);
        ControllerNetworkNode b = controller(60);
        NetworkNodeContainer first = () -> a;
        NetworkNodeContainer second = () -> b;
        PairConnections links = new PairConnections(first, second);

        assertTrue(builder.initialize(first, links));
        assertFalse(builder.initialize(second, links));
        assertSame(a.getNetwork(), b.getNetwork());
        assertEquals(
            100L,
            a.getNetwork()
                .getComponent(EnergyNetworkComponent.class)
                .getStored());

        links.connected = false;
        builder.update(first, links);
        assertNotSame(a.getNetwork(), b.getNetwork());
        assertEquals(
            40L,
            a.getNetwork()
                .getComponent(EnergyNetworkComponent.class)
                .getStored());
        assertEquals(
            60L,
            b.getNetwork()
                .getComponent(EnergyNetworkComponent.class)
                .getStored());
        links.connected = true;
        builder.update(first, links);
        assertSame(a.getNetwork(), b.getNetwork());
        assertEquals(
            100L,
            a.getNetwork()
                .getComponent(EnergyNetworkComponent.class)
                .getStored());

        links.connected = false;
        builder.remove(second, links);
        assertNull(b.getNetwork());
        assertEquals(
            40L,
            a.getNetwork()
                .getComponent(EnergyNetworkComponent.class)
                .getStored());
        builder.remove(first, links);
        assertNull(a.getNetwork());
    }

    private static ControllerNetworkNode controller(long charge) {
        EnergyStorageImpl battery = new EnergyStorageImpl(100);
        assertEquals(100L, battery.receive(Long.MAX_VALUE, SIMULATE));
        assertEquals(0L, battery.getStored());
        assertEquals(charge, battery.receive(charge, EXECUTE));
        ControllerNetworkNode node = new ControllerNetworkNode();
        node.setEnergyStorage(battery);
        assertEquals(ControllerEnergyState.OFF, node.getState());
        node.setActive(true);
        assertEquals(ControllerEnergyState.ON, node.getState());
        return node;
    }

    @Test
    public void explicitDenialOverridesAllowAndUnknownActorsUseFallback() {
        Permission read = new Permission() {};
        Permission write = new Permission() {};
        SecurityActor user = new SecurityActor() {};
        SecurityActor guest = new SecurityActor() {};
        SecurityNetworkComponentImpl security = new SecurityNetworkComponentImpl(SecurityPolicy.of(read, write));
        assertTrue(security.isAllowed(write, guest));
        SecurityDecisionProviderProxyNetworkNode manager = activeSecurityDecisionProvider(
            new SecurityDecisionProviderImpl().setDefaultPolicy(SecurityPolicy.of(read))
                .setPolicy(user, SecurityPolicy.of(read, write)));
        security.onContainerAdded(() -> manager);
        assertTrue(security.isAllowed(read, guest));
        assertFalse(security.isAllowed(write, guest));
        assertTrue(security.isAllowed(write, user));

        SecurityDecisionProviderProxyNetworkNode restriction = activeSecurityDecisionProvider(
            new SecurityDecisionProviderImpl().setPolicy(user, SecurityPolicy.of(read)));
        security.onContainerAdded(() -> restriction);
        assertFalse(security.isAllowed(write, user));
        restriction.setActive(false);
        assertTrue(security.isAllowed(write, user));
    }

    private static final class PairConnections implements ConnectionProvider {

        private final Set<NetworkNodeContainer> pair = new LinkedHashSet<>();
        private boolean connected = true;

        PairConnections(NetworkNodeContainer first, NetworkNodeContainer second) {
            pair.add(first);
            pair.add(second);
        }

        @Override
        public Connections findConnections(NetworkNodeContainer pivot, Set<NetworkNodeContainer> existing) {
            Set<NetworkNodeContainer> found = connected ? pair : Collections.singleton(pivot);
            Set<NetworkNodeContainer> added = new LinkedHashSet<>(found);
            added.removeAll(existing);
            Set<NetworkNodeContainer> removed = new LinkedHashSet<>(existing);
            removed.removeAll(found);
            return new Connections(found, added, removed);
        }

        @Override
        public List<NetworkNodeContainer> sortDeterministically(Set<NetworkNodeContainer> containers) {
            List<NetworkNodeContainer> sorted = new ArrayList<>(pair);
            sorted.retainAll(containers);
            return sorted;
        }
    }
}
