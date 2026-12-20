/* SPDX-License-Identifier: MIT */
package li.cil.oc2.bus;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.Config;
import li.cil.oc2.MachineHost;
import li.cil.oc2.api.API;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.device.vanilla.VanillaDevices;
import li.cil.oc2.device.world.WorldDevices;
import li.cil.oc2.integration.drivers.DriverTarget;
import li.cil.oc2.rpc.RpcDevice;

/**
 * Port of OC2's CommonDeviceBusController and BlockDeviceBusController. Only an explicit plug can
 * discover a device. A neighboring wire without a plug is just another bus element.
 */
public final class DeviceBus {

    // OC2 counts the controller and the internal item bus as two elements.
    private static final int MAX_ELEMENTS = 128;
    private static final int RETRY_INCOMPLETE = 200;
    private static final int RETRY_BAD_CONFIGURATION = 100;
    private static final String INCOMPLETE = "gui.oc2.computer.bus_state.incomplete";
    private static final String TOO_COMPLEX = "gui.oc2.computer.bus_state.too_complex";
    private static final String MULTIPLE = "gui.oc2.computer.bus_state.multiple_controllers";
    private static final String ROOT_LINKS = "busRootLinks";
    private static final Comparator<DeviceTile> BY_POSITION = Comparator.comparingInt((DeviceTile tile) -> tile.xCoord)
        .thenComparingInt(tile -> tile.yCoord)
        .thenComparingInt(tile -> tile.zCoord);

    private final MachineHost host;
    private Graph current = Graph.empty("");
    private List<DriverTarget> targets = Collections.emptyList();
    private boolean initial = true;
    private int delay;

    public DeviceBus(MachineHost host) {
        this.host = host;
    }

    public void invalidate() {
        delay = 0;
    }

    /** Release references to the scanned world's tiles after the host has unbound its devices. */
    public void reset() {
        current = Graph.empty("");
        targets = Collections.emptyList();
        initial = true;
        delay = 0;
    }

    /** Called on the world thread before touching the VM. Never expose a partial graph. */
    public boolean tick() {
        if (host.robot()) {
            boolean changed = initial;
            initial = false;
            return changed;
        }
        World world = host.world();
        if (world == null || world.isRemote) return false;
        if (delay > 0 && current.stillLoaded(world)) {
            delay--;
            return false;
        }
        Graph next = new Scan(world).collect();
        // A slow periodic scan also catches tile replacements which don't send neighbor updates.
        delay = (INCOMPLETE.equals(next.error) ? RETRY_INCOMPLETE : RETRY_BAD_CONFIGURATION) - 1;
        if (!initial && next.equals(current)) return false;
        initial = false;
        current = next;
        List<DriverTarget> drivers = new ArrayList<>();
        for (Port port : next.ports) {
            if (port.device instanceof DeviceTile) continue;
            drivers.add(new DriverTarget(port.x(), port.y(), port.z(), port.side(), port.id()));
        }
        targets = Collections.unmodifiableList(drivers);
        return true;
    }

    public String error() {
        return current.error;
    }

    public List<DeviceTile> peripherals() {
        return current.peripherals;
    }

    public List<DeviceTile> cables() {
        return current.cables;
    }

    public List<DriverTarget> driverTargets() {
        return targets;
    }

    public double energyPerTick() {
        return current.cables.size() * Config.busCableEnergyPerTick + current.plugs * Config.busInterfaceEnergyPerTick;
    }

    public void addExternalDevices(List<RpcDevice> out) {
        for (Port port : current.ports) {
            if (port.device instanceof DeviceTile || !port.present(host.world())) continue;
            // Both providers on this face share a UUID in the high-level API. Their MLAPI names
            // stay distinct, so a tank and an inventory can use the same method numbers.
            int x = port.x(), y = port.y(), z = port.z();
            ForgeDirection side = port.side();
            UUID id = port.id();
            String[] aliases = port.aliases();
            WorldDevices.addDevices(host, x, y, z, side, id, aliases, out);
            VanillaDevices.addDevices(host, x, y, z, side, id, aliases, out);
            API.addDevices(host, x, y, z, side, id, aliases, out);
        }
    }

    /** A physical OC2 device mounts once even if two different plugs give it names. */
    public void applyAliases(DeviceTile tile, List<RpcDevice> out, int fromIndex) {
        for (Port port : current.ports) {
            if (port.device != tile) continue;
            for (String alias : port.aliases()) {
                for (int i = fromIndex; i < out.size(); i++) {
                    out.set(
                        i,
                        out.get(i)
                            .withAlias(alias));
                }
            }
        }
    }

    private record Graph(String error, List<DeviceTile> cables, List<DeviceTile> peripherals, List<Port> ports,
        int plugs, Set<Long> remoteChunks) {

        static Graph empty(String error) {
            return new Graph(error, List.of(), List.of(), List.of(), 0, Set.of());
        }

        boolean stillLoaded(World world) {
            for (long chunk : remoteChunks) {
                if (!world.blockExists((int) (chunk >> 32) << 4, 0, (int) chunk << 4)) return false;
            }
            return true;
        }
    }

    private record Port(DeviceTile cable, ForgeDirection direction, Block block, TileEntity device, String name,
        UUID id) {

        int x() {
            return cable.xCoord + direction.offsetX;
        }

        int y() {
            return cable.yCoord + direction.offsetY;
        }

        int z() {
            return cable.zCoord + direction.offsetZ;
        }

        ForgeDirection side() {
            return direction.getOpposite();
        }

        boolean present(World world) {
            return world != null && world.blockExists(x(), y(), z())
                && world.getBlock(x(), y(), z()) == block
                && world.getTileEntity(x(), y(), z()) == device
                && (device == null || !device.isInvalid());
        }

        String[] aliases() {
            String registry = Block.blockRegistry.getNameForObject(block);
            if (registry == null || registry.isEmpty()) return name.isEmpty() ? new String[0] : new String[] { name };
            return name.isEmpty() ? new String[] { registry } : new String[] { registry, name };
        }
    }

    private final class Scan {

        private final World world;
        private final Set<DeviceTile> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Set<DeviceTile> devices = Collections.newSetFromMap(new IdentityHashMap<>());
        private final ArrayDeque<DeviceTile> pending = new ArrayDeque<>();
        private final List<Port> ports = new ArrayList<>();
        private final Set<Long> chunks = new LinkedHashSet<>();
        private final Map<DeviceTile, Port[]> previous = new IdentityHashMap<>();
        private int plugs;

        Scan(World world) {
            this.world = world;
            for (Port port : current.ports) {
                if (!(port.device instanceof DeviceTile)) {
                    previous.computeIfAbsent(port.cable, ignored -> new Port[6])[port.direction.ordinal()] = port;
                }
            }
        }

        Graph collect() {
            // A machine on a chunk border can run without an unused neighbor. Keep the last
            // confirmed plug faces in the tile (not its portable item) across saves and retries.
            int knownLinks = host instanceof DeviceTile root ? root.privateData()
                .getByte(ROOT_LINKS) & 0x3F : 0;
            int links = 0;
            boolean incomplete = false;
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                if (side == host.facing()) continue;
                int x = host.x() + side.offsetX, y = host.y() + side.offsetY, z = host.z() + side.offsetZ;
                if (y < 0 || y >= world.getHeight()) continue;
                if (!world.blockExists(x, y, z)) {
                    if ((knownLinks & side.flag) != 0) {
                        links |= side.flag;
                        incomplete = true;
                    }
                    continue;
                }
                DeviceTile cable = BusCable.at(world, x, y, z);
                if (cable != null && accessible(cable) && (BusCable.interfaces(cable) & side.getOpposite().flag) != 0) {
                    trackChunk(x, z);
                    links |= side.flag;
                    enqueue(cable);
                }
            }
            if (links != knownLinks && host instanceof DeviceTile root) {
                if (links == 0) root.privateData()
                    .removeTag(ROOT_LINKS);
                else root.privateData()
                    .setByte(ROOT_LINKS, (byte) links);
                host.changed();
            }
            if (incomplete) return Graph.empty(INCOMPLETE);
            while (!pending.isEmpty()) {
                DeviceTile cable = pending.removeFirst();
                String error = visit(cable);
                if (error != null) return Graph.empty(error);
            }
            List<DeviceTile> cables = new ArrayList<>(visited);
            List<DeviceTile> attached = new ArrayList<>(devices);
            // Changing the route through a loop must not reorder disks or their snapshot data.
            cables.sort(BY_POSITION);
            attached.sort(BY_POSITION);
            ports.sort(
                Comparator.comparing(Port::cable, BY_POSITION)
                    .thenComparing(Port::direction));
            return new Graph("", List.copyOf(cables), List.copyOf(attached), List.copyOf(ports), plugs, chunks);
        }

        private void trackChunk(int x, int z) {
            int cx = x >> 4, cz = z >> 4;
            if (cx != (host.x() >> 4) || cz != (host.z() >> 4)) {
                chunks.add(((long) cx << 32) | (cz & 0xFFFFFFFFL));
            }
        }

        private void enqueue(DeviceTile cable) {
            if (visited.add(cable)) pending.addLast(cable);
        }

        private boolean accessible(DeviceTile tile) {
            return !Config.ownerOnly || tile.owner() == null
                || tile.owner()
                    .equals(host.owner());
        }

        private String visit(DeviceTile cable) {
            int faces = BusCable.interfaces(cable);
            int knownLinks = BusCable.savedConnections(cable);
            int links = 0;
            plugs += Integer.bitCount(faces);
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                boolean plug = (faces & side.flag) != 0;
                if (!plug && !BusCable.hasCable(cable)) continue;
                int x = cable.xCoord + side.offsetX, y = cable.yCoord + side.offsetY, z = cable.zCoord + side.offsetZ;
                if (y < 0 || y >= world.getHeight()) continue;
                // Remember connected wire ends, just as the upstream block state does. An unused
                // face on a chunk border must not require loading an unrelated chunk.
                if (!world.blockExists(x, y, z)) {
                    if (plug || (knownLinks & side.flag) != 0) return INCOMPLETE;
                    continue;
                }
                if (!plug) {
                    DeviceTile neighbor = BusCable.at(world, x, y, z);
                    if (!BusCable.acceptsWire(neighbor, side.getOpposite()) || !accessible(neighbor)) continue;
                    trackChunk(x, z);
                    links |= side.flag;
                    enqueue(neighbor);
                    if (visited.size() + 2 > MAX_ELEMENTS) return TOO_COMPLEX;
                    continue;
                }
                trackChunk(x, z);
                TileEntity target = world.getTileEntity(x, y, z);
                if (target != null && target.isInvalid()) return INCOMPLETE;
                Block block = world.getBlock(x, y, z);
                refreshIdentity(cable, side, block, target);
                if (target instanceof DeviceTile device && !accessible(device)) continue;
                if (target instanceof MachineHost other) {
                    if (other != host && other.facing() != side.getOpposite()) return MULTIPLE;
                    continue;
                }
                if (target instanceof DeviceTile tile) {
                    if ("bus_cable".equals(tile.kind())) continue;
                    if ("keyboard".equals(tile.kind()) && side.getOpposite() != ForgeDirection.DOWN) continue;
                    if ("projector".equals(tile.kind()) && side != tile.facing()) continue;
                    if (claimedByOtherHost(tile)) return MULTIPLE;
                    devices.add(tile);
                }
                if (block.isAir(world, x, y, z)) continue;
                ports.add(
                    new Port(cable, side, block, target, BusCable.name(cable, side), BusCable.portId(cable, side)));
            }
            BusCable.saveConnections(cable, links);
            return null;
        }

        private void refreshIdentity(DeviceTile cable, ForgeDirection side, Block block, TileEntity target) {
            // A guest may still have the old inventory's address. Reusing the plug's old UUID
            // would silently redirect such calls to the replacement. Labels alone keep the UUID.
            Port[] oldPorts = previous.get(cable);
            if (oldPorts == null) return;
            Port old = oldPorts[side.ordinal()];
            if (old != null && (old.block != block || old.device != target)
                && old.id.equals(BusCable.portId(cable, side))) {
                BusCable.assignId(cable, side);
                cable.sync();
            }
        }

        private boolean claimedByOtherHost(DeviceTile tile) {
            MachineHost claimant = tile.controller();
            return claimant != null && claimant != host
                && claimant.world() == world
                && claimant instanceof DeviceTile machine
                && !machine.isInvalid()
                && world.blockExists(machine.xCoord, machine.yCoord, machine.zCoord)
                && world.getTileEntity(machine.xCoord, machine.yCoord, machine.zCoord) == machine;
        }
    }
}
