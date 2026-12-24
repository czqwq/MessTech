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
import java.util.WeakHashMap;

import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.api.API;
import li.cil.oc2.block.ComputerTile;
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
    private static final String FURNACE = "minecraft:furnace";
    private static final String LIT_FURNACE = "minecraft:lit_furnace";
    // Error graphs cannot claim a cable as their controller. Listen separately for edits until the
    // next scan so removing a branch can immediately correct a conflict or an oversized bus.
    // Both sides are weak and accessed exclusively on the logical server thread.
    private static final Map<DeviceTile, Set<DeviceBus>> WAITING = new WeakHashMap<>();
    private static final long[] NO_CHUNKS = new long[0];
    private static final String[] NO_ALIASES = new String[0];
    private static final Comparator<DeviceTile> BY_POSITION = Comparator.comparingInt((DeviceTile tile) -> tile.xCoord)
        .thenComparingInt(tile -> tile.yCoord)
        .thenComparingInt(tile -> tile.zCoord);

    private final MachineHost host;
    private final Set<DeviceTile> watched = Collections.newSetFromMap(new WeakHashMap<>());
    private final Map<DeviceTile, String[]> aliasesByTile = new IdentityHashMap<>();
    private Graph current = Graph.empty("");
    private List<DriverTarget> targets = Collections.emptyList();
    private long[] loaded = NO_CHUNKS;
    private long[] missing = NO_CHUNKS;
    private boolean initial = true;
    private int delay;

    public DeviceBus(MachineHost host) {
        this.host = host;
    }

    public void invalidate() {
        delay = 0;
    }

    public static void elementChanged(DeviceTile tile) {
        Set<DeviceBus> buses = WAITING.get(tile);
        if (buses != null) {
            for (DeviceBus bus : buses) bus.invalidate();
        }
    }

    private void watch(DeviceTile tile) {
        if (watched.add(tile)) {
            WAITING.computeIfAbsent(tile, key -> Collections.newSetFromMap(new WeakHashMap<>()))
                .add(this);
        }
    }

    private void stopWatching() {
        for (DeviceTile tile : watched) {
            Set<DeviceBus> buses = WAITING.get(tile);
            if (buses != null && buses.remove(this) && buses.isEmpty()) WAITING.remove(tile);
        }
        watched.clear();
    }

    /** Release references to the scanned world's tiles after the host has unbound its devices. */
    public void reset() {
        stopWatching();
        aliasesByTile.clear();
        loaded = missing = NO_CHUNKS;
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
        if (delay > 0 && unchanged(world, loaded, true) && unchanged(world, missing, false)) {
            delay--;
            return false;
        }
        stopWatching();
        Scan scan = new Scan(world);
        Graph next = scan.collect();
        // A failed scan publishes no devices but still knows which missing chunks to wait for.
        // Poll unique chunk coordinates, never block positions or tile entities, between scans.
        loaded = coordinates(scan.loadedChunks);
        missing = coordinates(scan.missingChunks);
        if (!next.error.isEmpty()) {
            for (DeviceTile cable : scan.visited) watch(cable);
            for (DeviceTile tile : scan.devices) watch(tile);
        }
        // A slow periodic scan also catches tile replacements which don't send neighbor updates.
        delay = (INCOMPLETE.equals(next.error) ? RETRY_INCOMPLETE : RETRY_BAD_CONFIGURATION) - 1;
        if (!initial && next.equals(current)) return false;
        initial = false;
        current = next;
        // Build once per topology change, in the same stable order as the physical plugs.
        aliasesByTile.clear();
        Map<DeviceTile, Set<String>> names = new IdentityHashMap<>();
        List<DriverTarget> drivers = new ArrayList<>();
        for (Port port : next.ports) {
            if (port.device instanceof ComputerTile) continue;
            if (port.device instanceof DeviceTile tile) {
                Collections.addAll(names.computeIfAbsent(tile, key -> new LinkedHashSet<>()), port.aliases());
            } else {
                drivers.add(new DriverTarget(port.x(), port.y(), port.z(), port.side(), port.id()));
            }
        }
        names.forEach((tile, values) -> aliasesByTile.put(tile, values.toArray(NO_ALIASES)));
        targets = Collections.unmodifiableList(drivers);
        return true;
    }

    private static long[] coordinates(Set<Long> chunks) {
        if (chunks.isEmpty()) return NO_CHUNKS;
        long[] result = new long[chunks.size()];
        int index = 0;
        for (long chunk : chunks) result[index++] = chunk;
        return result;
    }

    private static boolean unchanged(World world, long[] chunks, boolean wasLoaded) {
        for (long chunk : chunks) {
            if (world.blockExists((int) (chunk >> 32) << 4, 0, (int) chunk << 4) != wasLoaded) return false;
        }
        return true;
    }

    /** Distinguish an empty machine from one which has not yet scanned its driver endpoints. */
    public boolean ready() {
        return !initial && current.error.isEmpty();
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
        Set<DeviceTile> shared = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Port port : current.ports) {
            if (!port.present(host.world())) continue;
            // Both providers on this face share a UUID in the high-level API. Their MLAPI names
            // stay distinct, so a tank and an inventory can use the same method numbers.
            int x = port.x(), y = port.y(), z = port.z();
            ForgeDirection side = port.side();
            UUID id = port.id();
            String[] aliases = port.aliases();
            if (port.device instanceof ComputerTile computer) {
                // This front panel is only an inspection endpoint. Never pass the other machine
                // to generic providers, native OC drivers, or the controller attachment loop.
                if (computerAt(computer, port.block, x, y, z) && canInspect(computer) && computer.facing() == side) {
                    WorldDevices.addDevices(host, x, y, z, side, id, aliases, out);
                }
                continue;
            }
            if (port.device instanceof DeviceTile tile) {
                // A drive's read-only item handler is accessible on all sides. Its boot device
                // still belongs only to the rear interface, even if a different bus sees its front.
                if (shared.add(tile)) {
                    switch (tile.kind()) {
                        case "disk_drive", "flash_drive" -> WorldDevices
                            .addDevices(host, x, y, z, side, tile.deviceId(), aliasesFor(tile), out);
                        case "projector" -> {
                            // Power is visible on the sides too. The VM only maps the framebuffer
                            // from the rear and Energy.addDevices already supplies power in that case.
                            if (Config.useEnergy && tile.energyCapacity() > 0 && !current.peripherals.contains(tile)) {
                                int first = out.size();
                                WorldDevices.addEnergy(host, tile, out);
                                applyAliases(tile, out, first);
                            }
                        }
                    }
                }
            } else {
                WorldDevices.addDevices(host, x, y, z, side, id, aliases, out);
                VanillaDevices.addDevices(host, x, y, z, side, id, aliases, out);
            }
            API.addDevices(host, x, y, z, side, id, aliases, out);
        }
    }

    private String[] aliasesFor(DeviceTile tile) {
        return aliasesByTile.getOrDefault(tile, NO_ALIASES);
    }

    /** A physical OC2 device mounts once even if two different plugs give it names. */
    public void applyAliases(DeviceTile tile, List<RpcDevice> out, int fromIndex) {
        for (String alias : aliasesFor(tile)) {
            for (int i = fromIndex; i < out.size(); i++) {
                out.set(
                    i,
                    out.get(i)
                        .withAlias(alias));
            }
        }
    }

    private record Graph(String error, List<DeviceTile> cables, List<DeviceTile> peripherals, List<Port> ports,
        int plugs) {

        static Graph empty(String error) {
            return new Graph(error, List.of(), List.of(), List.of(), 0);
        }
    }

    private record Port(DeviceTile cable, ForgeDirection direction, Block block, int metadata, TileEntity device,
        String name, UUID id) {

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
                && (metadata < 0 || world.getBlockMetadata(x(), y(), z()) == metadata)
                && world.getTileEntity(x(), y(), z()) == device
                && (device == null || !device.isInvalid());
        }

        String[] aliases() {
            return portAliases(Block.blockRegistry.getNameForObject(block), device, name);
        }
    }

    static String[] portAliases(String registry, TileEntity device, String name) {
        if (registry == null || registry.isEmpty()) return name.isEmpty() ? NO_ALIASES : new String[] { name };
        boolean named = !name.isEmpty() && !name.equals(registry);
        if (LIT_FURNACE.equals(registry) && device instanceof TileEntityFurnace) {
            return named && !name.equals(FURNACE) ? new String[] { registry, FURNACE, name }
                : new String[] { registry, FURNACE };
        }
        return named ? new String[] { registry, name } : new String[] { registry };
    }

    /** Keep both bus and native driver addresses when vanilla swaps the block around the same furnace tile. */
    public static boolean sameTarget(Block before, TileEntity previous, Block after, TileEntity current) {
        if (previous != current) return false;
        if (before == after) return true;
        if (!(current instanceof TileEntityFurnace) || before == null || after == null) return false;
        return furnaceVariant(
            Block.blockRegistry.getNameForObject(before),
            Block.blockRegistry.getNameForObject(after));
    }

    /** Saved OC environments identify the old block by registry name, including its previous burning state. */
    public static boolean furnaceVariant(String before, String after) {
        return FURNACE.equals(before) && LIT_FURNACE.equals(after)
            || LIT_FURNACE.equals(before) && FURNACE.equals(after);
    }

    /** The requested face is on the target device and points toward the bus interface. */
    static boolean offers(String kind, ForgeDirection facing, ForgeDirection face) {
        return switch (kind) {
            case "disk_drive", "flash_drive", "projector" -> facing.getOpposite() == face;
            case "keyboard" -> face == ForgeDirection.DOWN;
            case "computer", "bus_cable", "network_connector", "network_hub", "terminal", "creative_energy" -> false;
            default -> true;
        };
    }

    private boolean computerAt(ComputerTile computer, Block block, int x, int y, int z) {
        return computer != host && block == Content.block("computer")
            && computer.world() == host.world()
            && computer.x() == x
            && computer.y() == y
            && computer.z() == z;
    }

    private boolean canInspect(ComputerTile computer) {
        return WorldDevices.ownersMatch(Config.ownerOnly, host.owner(), computer.owner());
    }

    private final class Scan {

        private final World world;
        private final Set<DeviceTile> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Set<DeviceTile> devices = Collections.newSetFromMap(new IdentityHashMap<>());
        private final ArrayDeque<DeviceTile> pending = new ArrayDeque<>();
        private final List<Port> ports = new ArrayList<>();
        private final Set<Long> loadedChunks = new LinkedHashSet<>();
        private final Set<Long> missingChunks = new LinkedHashSet<>();
        private final Map<DeviceTile, Port[]> previous = new IdentityHashMap<>();
        // Only explicit providers choose devices based on metadata. Built-in RPCs read live values
        // on demand, so a comparator's mode or tank's fill level need not remount the whole bus.
        private final boolean trackMetadata = API.hasBlockProviders();
        private int plugs;
        private boolean incomplete;

        Scan(World world) {
            this.world = world;
            for (Port port : current.ports) {
                previous.computeIfAbsent(port.cable, ignored -> new Port[6])[port.direction.ordinal()] = port;
            }
        }

        Graph collect() {
            // A machine on a chunk border can run without an unused neighbor. Keep the last
            // confirmed plug faces in the tile (not its portable item) across saves and retries.
            int knownLinks = host instanceof DeviceTile root ? root.privateData()
                .getByte(ROOT_LINKS) & 0x3F : 0;
            int links = 0;
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                if (side == host.facing()) continue;
                int x = host.x() + side.offsetX, y = host.y() + side.offsetY, z = host.z() + side.offsetZ;
                if (y < 0 || y >= world.getHeight()) continue;
                if (!available(x, y, z)) {
                    if ((knownLinks & side.flag) != 0) {
                        links |= side.flag;
                        incomplete = true;
                    }
                    continue;
                }
                DeviceTile cable = BusCable.at(world, x, y, z);
                if (cable != null && accessible(cable) && (BusCable.interfaces(cable) & side.getOpposite().flag) != 0) {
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
            while (!pending.isEmpty()) {
                DeviceTile cable = pending.removeFirst();
                String error = visit(cable);
                if (error != null) return Graph.empty(error);
            }
            if (incomplete) return Graph.empty(INCOMPLETE);
            List<DeviceTile> cables = new ArrayList<>(visited);
            List<DeviceTile> attached = new ArrayList<>(devices);
            // Changing the route through a loop must not reorder disks or their snapshot data.
            cables.sort(BY_POSITION);
            attached.sort(BY_POSITION);
            ports.sort(
                Comparator.comparing(Port::cable, BY_POSITION)
                    .thenComparing(Port::direction));
            return new Graph("", List.copyOf(cables), List.copyOf(attached), List.copyOf(ports), plugs);
        }

        private boolean available(int x, int y, int z) {
            boolean present = world.blockExists(x, y, z);
            int cx = x >> 4, cz = z >> 4;
            if (cx != (host.x() >> 4) || cz != (host.z() >> 4)) {
                (present ? loadedChunks : missingChunks).add(((long) cx << 32) | (cz & 0xFFFFFFFFL));
            }
            return present;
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
            boolean core = BusCable.hasCable(cable);
            int knownLinks = BusCable.savedConnections(cable);
            int links = 0;
            plugs += Integer.bitCount(faces);
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                boolean plug = (faces & side.flag) != 0;
                if (!plug && !core) continue;
                int x = cable.xCoord + side.offsetX, y = cable.yCoord + side.offsetY, z = cable.zCoord + side.offsetZ;
                if (y < 0 || y >= world.getHeight()) continue;
                // Remember connected wire ends, just as the upstream block state does. An unused
                // face on a chunk border must not require loading an unrelated chunk.
                if (!available(x, y, z)) {
                    if (plug || (knownLinks & side.flag) != 0) incomplete = true;
                    if (!plug) links |= knownLinks & side.flag;
                    continue;
                }
                if (!plug) {
                    DeviceTile neighbor = BusCable.at(world, x, y, z);
                    if (!BusCable.acceptsWire(neighbor, side.getOpposite()) || !accessible(neighbor)) continue;
                    links |= side.flag;
                    enqueue(neighbor);
                    if (visited.size() + 2 > MAX_ELEMENTS) return TOO_COMPLEX;
                    continue;
                }
                TileEntity target = world.getTileEntity(x, y, z);
                if (target != null && target.isInvalid()) {
                    incomplete = true;
                    continue;
                }
                Block block = world.getBlock(x, y, z);
                refreshIdentity(cable, side, block, target);
                if (target instanceof DeviceTile device && !accessible(device)) continue;
                if (target instanceof ComputerTile computer) {
                    if (!computerAt(computer, block, x, y, z)) continue;
                    if (computer.facing() != side.getOpposite()) return MULTIPLE;
                    // This 1.7.10 port keeps the front outside the controller network. Expose a
                    // read-only endpoint here without scanning the other computer's bus.
                    if (!canInspect(computer)) continue;
                } else if (target instanceof MachineHost other) {
                    if (other != host && other.facing() != side.getOpposite()) return MULTIPLE;
                    continue;
                } else if (block == Content.block("computer")) {
                    // A missing or mismatched tile must not turn a case into a generic driver target.
                    continue;
                } else if (target instanceof DeviceTile tile) {
                    if ("computer".equals(tile.kind())) continue;
                    if ("bus_cable".equals(tile.kind())) {
                        // Upstream both opposing interface plates offer DEVICE_BUS_ELEMENT even
                        // without cable cores. A plate facing a bare wire has no matching end.
                        if ((BusCable.interfaces(tile) & side.getOpposite().flag) != 0) {
                            enqueue(tile);
                            if (visited.size() + 2 > MAX_ELEMENTS) return TOO_COMPLEX;
                        }
                        continue;
                    }
                    if (offers(tile.kind(), tile.facing(), side.getOpposite())) {
                        devices.add(tile);
                        if (claimedByOtherHost(tile)) return MULTIPLE;
                    }
                }
                if (block.isAir(world, x, y, z)) continue;
                int metadata = trackMetadata && !(target instanceof ComputerTile) ? world.getBlockMetadata(x, y, z)
                    : -1;
                ports.add(
                    new Port(
                        cable,
                        side,
                        block,
                        metadata,
                        target,
                        BusCable.name(cable, side),
                        BusCable.portId(cable, side)));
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
            if (old == null || sameTarget(old.block, old.device, block, target)) return;
            if (old.id.equals(BusCable.portId(cable, side))) {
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
