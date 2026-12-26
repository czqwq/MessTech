package com.refinedmods.refinedstorage.legacy.network;

import static net.minecraftforge.common.util.ForgeDirection.EAST;
import static net.minecraftforge.common.util.ForgeDirection.NORTH;
import static net.minecraftforge.common.util.ForgeDirection.SOUTH;
import static net.minecraftforge.common.util.ForgeDirection.UP;
import static net.minecraftforge.common.util.ForgeDirection.WEST;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.StorageImpl;
import com.refinedmods.refinedstorage.legacy.RSNode;

public class NetworkGraphTest {

    /** A powered component for tests of network clients outside the graph package. */
    public static RSNetwork poweredNetwork(RSNode... devices) {
        List<RSNode> nodes = new ArrayList<>();
        nodes.add(new RSNode("creative_controller"));
        for (RSNode node : devices) nodes.add(node);
        RSNetwork network = new RSNetwork();
        network.assign(nodes, 1);
        network.power();
        for (RSNode node : nodes) node.active = network.online();
        assertTrue(network.online());
        return network;
    }

    private final NetworkGraph graph = new NetworkGraph();

    private NetworkEntry add(String id, int x, int z) {
        RSNode node = new RSNode(id);
        node.xCoord = x;
        node.zCoord = z;
        node.facing = NORTH.ordinal();
        NetworkEntry entry = new NetworkEntry(node, new NetworkEntry.Position(node));
        entry.enabled = true;
        graph.register(entry);
        return entry;
    }

    private boolean rebuild() {
        return graph.rebuild(new LinkedHashSet<>());
    }

    @Test
    public void physicalFacesAreSymmetricAndRespectCableColor() {
        RSNode cable = new RSNode("cable");
        RSNode bus = new RSNode("importer");
        cable.color = 14;
        bus.color = 11;
        bus.facing = WEST.ordinal();
        assertFalse(RSNetworks.connects(cable, WEST, bus));
        bus.color = 7;
        assertTrue(RSNetworks.connects(cable, WEST, bus));
        assertTrue(RSNetworks.connects(bus, EAST, cable));
        assertFalse(RSNetworks.connects(cable, EAST, bus));
        assertFalse(RSNetworks.connects(bus, WEST, cable));
        RSNode terminal = new RSNode("grid");
        terminal.color = 5;
        terminal.facing = SOUTH.ordinal();
        assertTrue(RSNetworks.connects(cable, EAST, terminal));
        assertFalse(RSNetworks.connects(cable, NORTH, terminal));
        assertFalse(RSNetworks.connects(new RSNode("security_manager"), UP, cable));
        assertFalse(RSNetworks.connects(cable, WEST, new RSNode("portable_grid")));
        RSNode antenna = new RSNode("wireless_transmitter");
        antenna.color = 3;
        antenna.facing = EAST.ordinal();
        assertTrue(RSNetworks.connects(antenna, EAST, cable));
        assertFalse(RSNetworks.connects(antenna, WEST, cable));
        RSNode crafter = new RSNode("autocrafter");
        crafter.facing = WEST.ordinal();
        assertFalse(RSNetworks.connects(crafter, WEST, cable));
        assertTrue(RSNetworks.connects(crafter, WEST, new RSNode("autocrafter")));
    }

    @Test
    public void controllerKeepsIdentityAcrossRemovalRejoinAndColorEdits() {
        NetworkEntry terminal = add("grid", 0, 0);
        NetworkEntry bridge = add("cable", 1, 0);
        NetworkEntry second = add("cable", 2, 0);
        NetworkEntry controller = add("controller", 3, 0);
        NetworkEntry other = add("grid", 99, 0);
        assertTrue(rebuild());
        RSNetwork original = terminal.node.network;
        long otherVersion = other.node.network.topologyRevision();
        assertSame(controller.node, original.controller());
        assertEquals(
            4,
            original.nodes()
                .size());
        assertFalse(rebuild());
        graph.remove(bridge);
        assertTrue(rebuild());
        assertSame(original, controller.node.network);
        assertNull(terminal.node.network.controller());
        assertEquals(
            2,
            original.nodes()
                .size());
        bridge = add("cable", 1, 0);
        assertTrue(rebuild());
        assertSame(original, terminal.node.network);
        bridge.node.color = 14;
        second.node.color = 11;
        graph.portsChanged(bridge);
        assertTrue(rebuild());
        assertNotSame(original, terminal.node.network);
        second.node.color = 7;
        graph.portsChanged(second);
        assertTrue(rebuild());
        assertSame(original, terminal.node.network);
        assertEquals(otherVersion, other.node.network.topologyRevision());
    }

    @Test
    public void removalOfFirstControllerKeepsRemainingControllerNetworkAndListeners() {
        NetworkEntry branch = add("grid", 0, 0);
        NetworkEntry first = add("controller", 1, 0);
        NetworkEntry remaining = add("controller", 2, 0);
        assertTrue(rebuild());
        RSNetwork powered = remaining.node.network;
        assertSame(first.node, powered.controller());
        graph.remove(first);
        assertTrue(rebuild());
        assertSame(powered, remaining.node.network);
        assertSame(remaining.node, powered.controller());
        assertNotSame(powered, branch.node.network);
        assertNull(branch.node.network.controller());
    }

    @Test
    public void controllersPoolInPositionOrderAndUnderpaymentDoesNotConsumeEnergy() {
        NetworkEntry first = add("controller", 0, 0);
        first.node.energy = 9;
        NetworkEntry load = add("grid", 1, 0);
        load.usage = 10;
        rebuild();
        RSNetwork network = first.node.network;
        network.power();
        assertFalse(network.online());
        assertEquals(9, first.node.energy);
        first.node.energy = 11;
        assertTrue(network.power());
        assertTrue(network.online());
        assertEquals(1, first.node.energy);
        NetworkEntry second = add("controller", 2, 0);
        second.node.energy = 8;
        assertFalse(network.online());
        rebuild();
        network.power();
        assertFalse(network.online());
        assertEquals(2, network.controllerCount());
        assertSame(first.node, network.controller());
        assertEquals(1, first.node.energy);
        assertEquals(8, second.node.energy);
        second.node.energy = 12;
        network.power();
        assertTrue(network.online());
        assertEquals(0, first.node.energy);
        assertEquals(3, second.node.energy);
        graph.remove(second);
        rebuild();
        first.node.energy = 100;
        first.node.network.power();
        assertTrue(first.node.network.online());
        assertEquals(90, first.node.energy);
    }

    @Test
    public void extendingCableRetainsLiveRemoteBranchUntilPostMergeAccessCheck() {
        NetworkEntry controller = add("controller", 0, 0);
        NetworkEntry transmitter = add("network_transmitter", 1, 0);
        NetworkEntry receiver = add("network_receiver", 8, 0);
        transmitter.receiver = receiver;
        receiver.senders.add(transmitter);
        assertTrue(rebuild());
        controller.node.energy = 20;
        controller.node.network.power();
        transmitter.node.active = true;
        NetworkEntry extension = add("cable", 9, 0);
        assertTrue(rebuild());
        assertSame(receiver, transmitter.receiver);
        assertSame(controller.node.network, extension.node.network);
        // A newly attached security manager or an invalid card can still veto the retained route.
        // The worldless fixture has no valid card, so this check must roll back the provisional join.
        assertTrue(graph.revokeLinks(new LinkedHashSet<>()));
        assertNull(transmitter.receiver);
        assertNotSame(controller.node.network, extension.node.network);
        assertSame(receiver.node.network, extension.node.network);
    }

    @Test
    public void missingReceiverBacksOffAndLoadedReceiverWakesLookups() {
        NetworkEntry controller = add("controller", 0, 0);
        NetworkEntry transmitter = add("network_transmitter", 1, 0);
        controller.node.energy = 20;
        rebuild();
        controller.node.network.power();
        transmitter.node.active = true;
        assertFalse(rebuild());
        assertEquals(RSNetworks.ticks() + 100, transmitter.retryAfter);
        assertTrue(transmitter.waitingForReceiver);
        long observed = transmitter.receiverEpoch;
        add("network_receiver", 8, 0);
        assertTrue(rebuild());
        assertEquals(observed, transmitter.receiverEpoch);
        // Now that the new receiver has an assigned component, revisit the lookup even before the deadline.
        assertFalse(rebuild());
        assertTrue(transmitter.receiverEpoch > observed);
    }

    @Test
    public void insufficientRemotePowerDefersRejoinWithoutHoldingLocalNetworkOffline() {
        NetworkEntry controller = add("controller", 0, 0);
        NetworkEntry transmitter = add("network_transmitter", 1, 0);
        NetworkEntry receiver = add("network_receiver", 8, 0);
        transmitter.usage = 1;
        receiver.usage = 10;
        controller.node.energy = 3;
        transmitter.receiver = receiver;
        receiver.senders.add(transmitter);
        // Simulate an existing remote connection after its combined load exhausted the available power.
        rebuild();
        assertSame(controller.node.network, receiver.node.network);
        controller.node.network.power();
        assertFalse(controller.node.network.online());
        assertEquals(3, controller.node.energy);
        assertEquals(0, transmitter.retryAfter);
        assertTrue(rebuild());
        assertNull(transmitter.receiver);
        assertEquals(RSNetworks.ticks() + 100, transmitter.retryAfter);
        assertFalse(transmitter.waitingForReceiver);
        assertTrue(controller.node.network.power());
        assertTrue(controller.node.network.online());
        assertEquals(2, controller.node.energy);
    }

    @Test
    public void relayDiamondSeesEachBufferOnlyOnceAndCreativeCapacitySaturates() {
        RSNode controller = new RSNode("controller");
        controller.energy = 41;
        NetworkPower source = new NetworkPower();
        source.assign(List.of(controller));
        NetworkPower left = new NetworkPower();
        left.borrow(source);
        NetworkPower right = new NetworkPower();
        right.borrow(source);
        NetworkPower end = new NetworkPower();
        end.borrow(left);
        end.borrow(right);
        assertEquals(41, end.stored());
        assertFalse(end.debit(42));
        assertEquals(41, controller.energy);
        assertTrue(end.debit(40));
        assertEquals(1, controller.energy);
        end.assign(List.of(controller, new RSNode("creative_controller")));
        assertEquals(Long.MAX_VALUE, end.stored());
        assertEquals(Long.MAX_VALUE, end.capacity());
        assertTrue(end.debit(2500));
        assertEquals(0, controller.energy);
    }

    @Test
    public void redstoneDisabledControllersAreSkippedUntilReenabled() {
        RSNode disabled = new RSNode("controller");
        disabled.energy = 5;
        disabled.redstone = 1;
        RSNode enabled = new RSNode("controller");
        enabled.energy = 4;
        NetworkPower power = new NetworkPower();
        power.assign(List.of(disabled, enabled));
        assertEquals(4, power.stored());
        assertFalse(power.debit(9));
        disabled.redstone = 0;
        power.reset();
        assertTrue(power.debit(9));
        assertEquals(0, disabled.energy);
        assertEquals(0, enabled.energy);
    }

    @Test
    public void veryLongRingsCanBeSplitWithoutRecursion() {
        List<NetworkEntry> row = new ArrayList<>();
        for (int i = 0; i < 2048; i++) {
            row.add(add("cable", i, 0));
            add("cable", i, 1);
        }
        rebuild();
        assertEquals(
            1,
            graph.networks()
                .size());
        graph.remove(row.get(1000));
        graph.remove(graph.at(new NetworkEntry.Position(null, 1000, 0, 1)));
        rebuild();
        assertEquals(
            2,
            graph.networks()
                .size());
        assertEquals(
            2000,
            row.get(0).node.network.nodes()
                .size());
        assertEquals(
            2094,
            row.get(2047).node.network.nodes()
                .size());
    }

    @Test
    public void rootRevisionFollowsActualContentChangesOnly() {
        RSNetwork network = new RSNetwork();
        StorageImpl disk = new StorageImpl();
        ResourceKey iron = new ResourceKey() {};
        network.storage()
            .addSource(disk);
        long empty = network.revision();
        assertEquals(
            20,
            network.storage()
                .insert(iron, 20, Action.SIMULATE, Actor.EMPTY));
        assertEquals(empty, network.revision());
        assertEquals(
            20,
            network.storage()
                .insert(iron, 20, Action.EXECUTE, Actor.EMPTY));
        assertTrue(network.revision() > empty);
        long full = network.revision();
        network.storage()
            .removeSource(disk);
        assertTrue(network.revision() > full);
        assertEquals(
            0,
            network.storage()
                .get(iron));
    }
}
