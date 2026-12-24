/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.drivers;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;

import net.minecraft.block.Block;
import net.minecraft.block.BlockCommandBlock;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityCommandBlock;
import net.minecraft.world.World;

import cpw.mods.fml.common.Loader;
import li.cil.oc.api.Driver;
import li.cil.oc.api.driver.SidedBlock;
import li.cil.oc.api.network.Component;
import li.cil.oc.api.network.Environment;
import li.cil.oc.api.network.ManagedEnvironment;
import li.cil.oc.api.network.Node;
import li.cil.oc.api.network.SidedEnvironment;
import li.cil.oc.server.network.Network;
import li.cil.oc2.Config;
import li.cil.oc2.MachineHost;
import li.cil.oc2.OC2;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.bus.DeviceBus;
import li.cil.oc2.device.world.WorldDevices;
import li.cil.oc2.integration.computronics.ComputronicsRack;

/**
 * OC's adapter lifecycle on the external faces of one OC2 bus. Only instantiated by the optional native bridge, on
 * the server. OC's driver registry supplies the composite environment, including add-on drivers and converters.
 */
public final class NativeDrivers {

    private static final String TAG = "oc2:drivers";
    private static final String OC_BLOCK_PREFIX = "OpenComputers:";
    private static final int MAX_SAVED = 128 * 6; // At most six plugs per element of DeviceBus.
    private static final int RECHECK_TICKS = 100;

    private final MachineHost host;
    private final Node computer;
    private final ComputronicsRack rack;
    private final Map<UUID, Binding> mounted = new LinkedHashMap<>();
    private final Map<Node, Binding> nodes = new IdentityHashMap<>();
    private final Map<UUID, NBTTagCompound> pending = new LinkedHashMap<>();
    private List<DriverTarget> scanned;
    private int recheck;
    private long warnAfter;

    public NativeDrivers(MachineHost host, Node computer) {
        this.host = host;
        this.computer = computer;
        rack = new ComputronicsRack(host, computer);
    }

    public int slot(String address) {
        return rack.slot(address);
    }

    /** Flush card state before an inventory operation copies the stack. No external tile is consulted here. */
    public void saveCards() {
        rack.save();
    }

    public <T> T withPower(Component component, String method, Callable<T> action) throws Exception {
        return rack.withPower(component, method, action);
    }

    public <T> T withPower(Component component, String method, Object[] args, Callable<T> action) throws Exception {
        return rack.withPower(component, method, args, action);
    }

    public void tick() {
        rack.tick();
        if (host.robot()) return; // Robots have a private network for internal upgrades only.
        if (recheck > 0) recheck--;
        syncDrivers();
        if (mounted.isEmpty()) return;
        for (var it = mounted.values()
            .iterator(); it.hasNext();) {
            Binding binding = it.next();
            boolean preserve = false;
            try {
                preserve = !loaded(host.world(), binding.attachment.target);
                if (!preserve && binding.present(host.world())) {
                    if (binding.attachment.connected(computer)) {
                        binding.attachment.tick();
                        continue;
                    }
                    // The wire graph can split or be rebuilt while the physical device stays put.
                    preserve = true;
                }
                recheck = 0;
            } catch (Exception | LinkageError error) {
                warn(binding.attachment.target, error);
            }
            it.remove();
            // Bus scanning follows the OC tick. In particular a neighboring chunk may already have unloaded.
            detach(binding, preserve);
        }
    }

    /** After a bus scan or inventory change, retire stale cards without ticking any driver a second time. */
    public void sync() {
        rack.detachMissing();
        if (!host.robot()) syncDrivers();
    }

    private void syncDrivers() {
        if (!Config.allowOCComponents || computer.network() == null
            || !host.state()
                .busReady()) {
            // The first OC tick runs before DeviceBus has scanned, and some external chunks may take longer.
            // Only a completed scan can decide that a saved port is really gone.
            if (!mounted.isEmpty()) clear(true);
            scanned = null;
            return;
        }
        List<DriverTarget> targets = host.state()
            .driverTargets();
        // The bus replaces its immutable list on a topology change. Periodically re-check drivers too, e.g. an AE2
        // cable may gain or lose an import bus without changing the block, metadata, or tile entity.
        if (targets != scanned || recheck <= 0) {
            reconcile(targets);
            recheck = RECHECK_TICKS;
            scanned = targets;
        }
    }

    private void reconcile(List<DriverTarget> targets) {
        if (targets.isEmpty() && mounted.isEmpty() && pending.isEmpty()) return;
        Set<UUID> wanted = new HashSet<>();
        for (DriverTarget target : targets) {
            if (!wanted.add(target.id())) continue;
            try {
                bind(target);
            } catch (Exception | LinkageError error) {
                // A faulty or version-mismatched add-on must not disable other plugs or stop the server tick.
                unbind(target.id());
                warn(target, error);
            }
        }
        for (var it = mounted.entrySet()
            .iterator(); it.hasNext();) {
            var entry = it.next();
            if (wanted.contains(entry.getKey())) continue;
            Binding binding = entry.getValue();
            it.remove();
            detach(binding, false);
        }
        pending.keySet()
            .retainAll(wanted);
    }

    private void bind(DriverTarget target) {
        World world = host.world();
        int x = target.x(), y = target.y(), z = target.z();
        if (!loaded(world, target)) return;
        Block block = world.getBlock(x, y, z);
        TileEntity tile = world.getTileEntity(x, y, z);
        String name = Block.blockRegistry.getNameForObject(block);
        if (name == null || name.isEmpty()
            || name.regionMatches(true, 0, OC_BLOCK_PREFIX, 0, OC_BLOCK_PREFIX.length())
            || tile instanceof DeviceTile
            || tile instanceof TileEntityCommandBlock
            || block instanceof BlockCommandBlock
            || block.isAir(world, x, y, z)
            || tile != null && tile.isInvalid()
            || hasNativeNode(tile, target)) {
            unbind(target.id());
            return;
        }
        // Matching, Forge's right-click event and creating the environment all run third-party code. The event
        // may replace a GT machine or an AE2 part without changing its host block or tile entity.
        DriverContents contents = DriverContents.capture(tile);
        SidedBlock driver = Driver.driverFor(world, x, y, z, target.side());
        if (driver == null || !allowed(target)
            || !present(world, target, block, tile)
            || !contents.current()
            || hasNativeNode(tile, target)) {
            unbind(target.id());
            return;
        }
        Binding previous = mounted.get(target.id());
        if (previous != null) {
            if (previous.attachment.target.equals(target)
                && DeviceBus.sameTarget(previous.block, previous.tile, block, tile)
                && previous.contents.current()
                && previous.driver.equals(driver)) {
                if (previous.attachment.connected(computer)) return;
                mounted.remove(target.id());
                detach(previous, true);
            } else unbind(target.id());
        }
        ManagedEnvironment environment = driver.createEnvironment(world, x, y, z, target.side());
        if (environment == null) return;
        // Consume a bad snapshot if load throws, allowing a clean retry. A temporary connection failure
        // must keep the original snapshot until the native network is ready.
        NBTTagCompound saved = pending.remove(target.id());
        if (saved != null && !contents.matches(saved)) saved = null;
        DriverAttachment attachment = DriverAttachment.attach(target, name, computer, environment, saved);
        if (attachment == null) {
            if (saved != null) pending.put(target.id(), saved);
            return;
        }
        Binding binding = new Binding(block, tile, contents, driver, attachment);
        mounted.put(target.id(), binding);
        nodes.put(attachment.component, binding);
        if (!binding.present(world)) {
            unbind(target.id());
            return;
        }
        // OC's compound wrapper hides its individual components. Their signals can still arrive with their own
        // source addresses. Remember them for the same stale-target checks without making them guest-callable.
        for (Node child : attachment.children) nodes.put(child, binding);
        host.changed();
    }

    static boolean hasNativeNode(TileEntity tile, DriverTarget target) {
        // Consult OC's own face lookup: an AE cable can expose an OC P2P node on just one side, a
        // SimpleComponent can reject faces, and a ForgeMultipart host may carry an OC cable part.
        return tile != null
            && (tile instanceof Environment || tile instanceof SidedEnvironment || Loader.isModLoaded("ForgeMultipart"))
            && Network.getNetworkNode(tile, target.side())
                .isDefined();
    }

    private boolean allowed(DriverTarget target) {
        return WorldDevices.canAccess(host, target.x(), target.y(), target.z(), target.side());
    }

    /** Cheap discovery and event filter. Native components already on the wire use normal OC visibility rules. */
    public boolean valid(Node node) {
        Binding binding = nodes.get(node);
        if (binding == null) return true;
        try {
            List<DriverTarget> targets = host.state()
                .driverTargets();
            return Config.allowOCComponents && host.state()
                .busReady()
                && (targets == scanned || targets.contains(binding.attachment.target))
                && binding.attachment.connected(computer)
                && binding.present(host.world());
        } catch (Exception | LinkageError error) {
            // OC also asks about visibility while processing signals and refreshing its component list.
            warn(binding.attachment.target, error);
            return false;
        }
    }

    /** Re-check Forge permissions immediately before dispatching an OC callback, including on an existing proxy. */
    public void check(Component component) {
        Binding binding = nodes.get(component);
        if (binding == null) return;
        // A Forge interaction listener may have replaced the tile or invalidated the bus during the permission check.
        if (!valid(component) || !allowed(binding.attachment.target)
            || nodes.get(component) != binding
            || !valid(component)) {
            throw new IllegalStateException("OC adapter target is unloaded or protected");
        }
    }

    private static boolean loaded(World world, DriverTarget target) {
        return world != null && !world.isRemote && world.blockExists(target.x(), target.y(), target.z());
    }

    private static boolean present(World world, DriverTarget target, Block block, TileEntity tile) {
        return loaded(world, target) && (tile == null || !tile.isInvalid())
            && DeviceBus.sameTarget(
                block,
                tile,
                world.getBlock(target.x(), target.y(), target.z()),
                world.getTileEntity(target.x(), target.y(), target.z()));
    }

    public void restore(NBTTagCompound tag) {
        pending.clear();
        if (host.robot() || !tag.hasKey(TAG, 9)) return;
        NBTTagList list = tag.getTagList(TAG, 10);
        for (int i = 0; i < Math.min(list.tagCount(), MAX_SAVED); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            if (!entry.hasKey("id", 8) || !entry.hasKey("data", 10)) continue;
            String id = entry.getString("id");
            if (id.length() != 36) continue;
            try {
                pending.put(UUID.fromString(id), (NBTTagCompound) entry.copy());
            } catch (IllegalArgumentException ignored) {
                // Invalid saved port. Let OC assign a fresh address when that port is rediscovered.
            }
        }
    }

    public void save(NBTTagCompound tag) {
        saveCards();
        if (host.robot()) return;
        NBTTagList list = new NBTTagList();
        for (Binding binding : mounted.values()) {
            NBTTagCompound data = snapshot(binding);
            if (data != null) list.appendTag(data);
        }
        for (NBTTagCompound data : pending.values()) {
            if (list.tagCount() >= MAX_SAVED) break;
            list.appendTag(data.copy());
        }
        tag.setTag(TAG, list);
    }

    private NBTTagCompound snapshot(Binding binding) {
        try {
            NBTTagCompound saved = binding.attachment.save();
            binding.contents.save(saved);
            return saved;
        } catch (Exception | LinkageError error) {
            warn(binding.attachment.target, error);
            return null;
        }
    }

    private void unbind(UUID id) {
        Binding binding = mounted.remove(id);
        if (binding != null) detach(binding, false);
    }

    private void detach(Binding binding, boolean preserve) {
        if (preserve) {
            NBTTagCompound saved = snapshot(binding);
            if (saved != null) pending.put(binding.attachment.target.id(), saved);
        }
        try {
            binding.attachment.close();
        } catch (Exception | LinkageError error) {
            warn(binding.attachment.target, error);
        } finally {
            nodes.remove(binding.attachment.component);
            for (Node child : binding.attachment.children) nodes.remove(child);
        }
    }

    private void clear(boolean preserve) {
        for (Binding binding : new ArrayList<>(mounted.values())) detach(binding, preserve);
        mounted.clear();
        nodes.clear();
    }

    public void remove() {
        try {
            rack.remove();
        } finally {
            clear(false);
            pending.clear();
            scanned = null;
        }
    }

    private void warn(DriverTarget target, Throwable error) {
        World world = host.world();
        long now = world == null ? 0 : world.getTotalWorldTime();
        if (now < warnAfter) return;
        warnAfter = now + 1200;
        OC2.LOG.warn("OC block driver failed at " + target, error);
    }

    private record Binding(Block block, TileEntity tile, DriverContents contents, SidedBlock driver,
        DriverAttachment attachment) {

        boolean present(World world) {
            return NativeDrivers.present(world, attachment.target, block, tile) && contents.current()
                && !hasNativeNode(tile, attachment.target);
        }
    }
}
