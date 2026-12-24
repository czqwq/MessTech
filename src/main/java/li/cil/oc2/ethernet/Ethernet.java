/* SPDX-License-Identifier: MIT */

package li.cil.oc2.ethernet;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.Config;
import li.cil.oc2.block.DeviceTile;

/** Server-thread Ethernet switching. A frame crosses each relay at most once, even in a ring. */
final class Ethernet {

    static final int CABLE_BYTES_PER_TICK = 64 * 1024 / 20;
    private static final int MAX_RELAYS_PER_FRAME = 1024;
    private static final int MIN_BILLED_SIZE = 42;
    private static final int HEADER_SIZE = 14;
    private static final int MAX_FRAME_SIZE = HEADER_SIZE + 4 + 9000;
    private static final String HUB = "network_hub";

    private static final Map<DeviceTile, List<Port>> PORTS = new IdentityHashMap<>();
    private static final Map<DeviceTile, Budget> BUDGETS = new WeakHashMap<>();

    private Ethernet() {}

    static boolean valid(byte[] frame) {
        return frame != null && frame.length >= HEADER_SIZE && frame.length <= MAX_FRAME_SIZE;
    }

    static int cost(byte[] frame) {
        return Math.max(frame.length, MIN_BILLED_SIZE);
    }

    static ForgeDirection toLocal(ForgeDirection side, ForgeDirection front) {
        if (side.offsetY != 0) return side;
        return switch (front) {
            case NORTH -> side.getOpposite();
            case EAST -> side.getRotation(ForgeDirection.UP);
            case WEST -> side.getRotation(ForgeDirection.DOWN);
            default -> side;
        };
    }

    static DeviceTile tileAt(World world, int x, int y, int z) {
        if (world == null || !world.blockExists(x, y, z)) return null;
        TileEntity tile = world.getTileEntity(x, y, z);
        return tile instanceof DeviceTile device && !device.isInvalid() ? device : null;
    }

    static DeviceTile neighbor(DeviceTile tile, ForgeDirection side) {
        return tileAt(
            tile.getWorldObj(),
            tile.xCoord + side.offsetX,
            tile.yCoord + side.offsetY,
            tile.zCoord + side.offsetZ);
    }

    static void bind(DeviceTile tile, Port value) {
        PORTS.computeIfAbsent(tile, key -> new ArrayList<>())
            .add(value);
    }

    static void remove(DeviceTile tile, Port value) {
        List<Port> ports = PORTS.get(tile);
        if (ports == null) return;
        if (value != null) ports.remove(value);
        if (value == null || ports.isEmpty()) PORTS.remove(tile);
    }

    static void clear() {
        PORTS.clear();
        BUDGETS.clear();
    }

    static boolean receiveOCFrame(DeviceTile tile, byte[] frame) {
        List<Port> ports = PORTS.get(tile);
        if (ports == null || tile.isInvalid()) return false;
        boolean accepted = false;
        for (Port port : ports) {
            if (port.nic) {
                port.receive.accept(frame);
                accepted = true;
            }
        }
        return accepted;
    }

    static boolean connected(DeviceTile tile) {
        if (tile.isInvalid() || tile.getWorldObj() == null || tile.getWorldObj().isRemote) return false;
        if (NetworkCable.isConnector(tile)) {
            ForgeDirection facing = tile.facing();
            DeviceTile host = neighbor(tile, facing.getOpposite());
            return hasPort(tile, facing.getOpposite()) || canRelay(host, facing.getOpposite()) || hasPort(host, facing);
        }
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (hasPort(tile, side) && canRelay(neighbor(tile, side), side)) return true;
        }
        return false;
    }

    private static boolean hasPort(DeviceTile tile, ForgeDirection side) {
        List<Port> ports = PORTS.get(tile);
        if (ports == null) return false;
        for (Port port : ports) {
            if (port.enabled.test(side)) return true;
        }
        return false;
    }

    /** A connector exchanges frames with its attached block only, a hub uses all six faces. */
    private static boolean canRelay(DeviceTile tile, ForgeDirection direction) {
        return tile != null
            && (HUB.equals(tile.kind()) || NetworkCable.isConnector(tile) && tile.facing() == direction);
    }

    static boolean transmit(DeviceTile from, Port source, byte[] frame) {
        List<Port> ports = PORTS.get(from);
        if (ports == null || ports.isEmpty() || from.isInvalid() || from.getWorldObj().isRemote) return false;
        if (source == null) source = ports.get(0);
        else if (!ports.contains(source)) return false;
        Delivery delivery = new Delivery(from, source, frame);
        // A non-OC2 computer has no DeviceTile of its own. Its port lives on the connector's backing face.
        if (NetworkCable.isConnector(from)) {
            return source.enabled.test(
                from.facing()
                    .getOpposite())
                && delivery.enqueue(from, Config.ethernetFrameTimeToLive)
                && delivery.forward();
        }
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (!source.enabled.test(side)) continue;
            DeviceTile next = neighbor(from, side);
            if (!canRelay(next, side) || !delivery.enqueue(next, Config.ethernetFrameTimeToLive)) continue;
            // Cards on the same local side share a segment (upstream CompoundNetworkInterface).
            for (Port sibling : ports) {
                if (sibling != source && sibling.enabled.test(side)) delivery.deliver(sibling);
            }
        }
        return delivery.forward();
    }

    static final class Port {

        private final Predicate<ForgeDirection> enabled;
        private final Consumer<byte[]> receive;
        private final boolean nic;

        Port(Predicate<ForgeDirection> enabled, Consumer<byte[]> receive, boolean nic) {
            this.enabled = enabled;
            this.receive = receive;
            this.nic = nic;
        }
    }

    /** One shared budget per physical block, regardless of the number of sources on its links. */
    private static final class Budget {

        private long tick = Long.MIN_VALUE;
        private int spent;

        boolean allow(DeviceTile tile, byte[] frame) {
            long now = tile.getWorldObj()
                .getTotalWorldTime();
            if (tick != now) {
                tick = now;
                spent = 0;
            }
            if (HUB.equals(tile.kind())) {
                if (spent >= Config.hubEthernetFramesPerTick) return false;
                spent++;
            } else {
                if (spent >= CABLE_BYTES_PER_TICK) return false;
                // Permit a single large frame to cross the remaining tick boundary.
                spent += cost(frame);
            }
            return true;
        }
    }

    private static final class Delivery {

        private final DeviceTile source;
        private final byte[] frame;
        private final Set<Port> delivered = new HashSet<>();
        private final Set<DeviceTile> visited = new HashSet<>();
        private final ArrayDeque<Hop> pending = new ArrayDeque<>();

        Delivery(DeviceTile source, Port sender, byte[] frame) {
            this.source = source;
            this.frame = frame;
            // A relay can return the frame to another face of the same chassis. Suppress only the sender.
            delivered.add(sender);
        }

        private boolean enqueue(DeviceTile tile, int ttl) {
            if (ttl <= 0 || visited.size() >= MAX_RELAYS_PER_FRAME || !visited.add(tile)) return false;
            if (!BUDGETS.computeIfAbsent(tile, key -> new Budget())
                .allow(tile, frame)) return false;
            pending.addLast(new Hop(tile, ttl - 1));
            return true;
        }

        private void deliver(Port port) {
            if (delivered.add(port)) port.receive.accept(frame);
        }

        private void adjacent(Hop hop, ForgeDirection side) {
            DeviceTile tile = neighbor(hop.tile, side);
            if (tile == null) return;
            if (canRelay(tile, side)) {
                enqueue(tile, hop.ttl);
                return;
            }
            List<Port> ports = PORTS.get(tile);
            if (ports == null) return;
            for (Port port : ports) {
                if (port.enabled.test(side.getOpposite())) deliver(port);
            }
        }

        private boolean forward() {
            if (pending.isEmpty()) return false;
            while (!pending.isEmpty()) {
                Hop hop = pending.removeFirst();
                if (hop.tile.isInvalid()) continue;
                if (HUB.equals(hop.tile.kind())) {
                    for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) adjacent(hop, side);
                } else {
                    if (hop.tile != source) {
                        List<Port> sockets = PORTS.get(hop.tile);
                        if (sockets != null) {
                            for (Port socket : sockets) {
                                if (socket.enabled.test(
                                    hop.tile.facing()
                                        .getOpposite()))
                                    deliver(socket);
                            }
                        }
                    }
                    adjacent(
                        hop,
                        hop.tile.facing()
                            .getOpposite());
                    if (hop.ttl <= 0) continue;
                    for (int i = 0; i < NetworkCable.MAX_CONNECTIONS; i++) {
                        DeviceTile remote = NetworkCable.peer(hop.tile, i);
                        if (remote != null) enqueue(remote, hop.ttl);
                    }
                }
            }
            return true;
        }
    }

    private record Hop(DeviceTile tile, int ttl) {}
}
