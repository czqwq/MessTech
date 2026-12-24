package com.refinedmods.refinedstorage.legacy.network;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.craft.RSCrafting;
import com.refinedmods.refinedstorage.legacy.external.RSExternal;
import com.refinedmods.refinedstorage.legacy.network.NetworkEntry.Position;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;
import com.refinedmods.refinedstorage.legacy.relay.RSRelay;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.storage.RSStorage;

/** Server-thread lifecycle of the loaded networks across all dimensions. */
public final class RSNetworks {

    private static final NetworkGraph GRAPH = new NetworkGraph();
    private static final Set<NetworkEntry> CHANGED = new LinkedHashSet<>();
    private static final Set<NetworkEntry> ACTIVATION = new LinkedHashSet<>();
    private static final Set<NetworkEntry> REDSTONE = new LinkedHashSet<>();
    private static final Set<NetworkEntry> EXTERNAL = new LinkedHashSet<>();
    private static long ticks;
    private static boolean relayDirty;

    private RSNetworks() {}

    public static long ticks() {
        return ticks;
    }

    /** Physical contact for the model. Isolated relays still display their output cable. */
    public static boolean connects(RSNode a, ForgeDirection toB, RSNode b) {
        return a != null && b != null
            && a != b
            && a.id != null
            && b.id != null
            && toB != null
            && toB != ForgeDirection.UNKNOWN
            && NetworkFaces.accepts(a.id, a.facing, toB, b.id)
            && NetworkFaces.accepts(b.id, b.facing, toB.getOpposite(), a.id)
            && NetworkFaces.colorsMatch(a.id, a.color, b.id, b.color);
    }

    /** Contact on the same physical network. Output-only ports are handled separately by RSRelay. */
    public static boolean joined(RSNode a, ForgeDirection toB, RSNode b) {
        return connects(a, toB, b) && through(a, toB) && through(b, toB.getOpposite());
    }

    private static boolean through(RSNode node, ForgeDirection side) {
        return !node.is("relay") || node.facing != side.ordinal() || (RSRelay.through(node) && node.enabled());
    }

    /** Recheck a pending redstone edit without polling all neighboring blocks for every transferred item. */
    public static boolean exporting(RSNode relay) {
        NetworkEntry entry = GRAPH.entry(relay);
        return entry != null && relay.online() && (!CHANGED.contains(entry) || relay.enabled());
    }

    public static void register(RSNode node) {
        if (node == null || node.isInvalid()
            || node.getWorldObj() == null
            || node.getWorldObj().isRemote
            || node.id == null
            || node.id.isEmpty()
            || RSContent.isPortable(node.id)
            || node.is("machine_casing")) {
            return;
        }
        NetworkEntry existing = GRAPH.entry(node);
        if (existing != null && existing.position.x() == node.xCoord
            && existing.position.y() == node.yCoord
            && existing.position.z() == node.zCoord
            && existing.position.world() == node.getWorldObj()) return;
        if (existing != null) remove(node);
        Position position = new Position(node);
        NetworkEntry previous = GRAPH.at(position);
        if (previous != null) previous.node.disconnect();
        NetworkEntry entry = new NetworkEntry(node, position);
        GRAPH.register(entry);
        CHANGED.add(entry);
    }

    public static void changed(RSNode node) {
        if (node == null || node.getWorldObj() == null || node.getWorldObj().isRemote) return;
        NetworkEntry entry = GRAPH.entry(node);
        if (entry == null) return;
        if ((node.is("relay") && (node.revision != entry.revision || entry.enabled != node.enabled()))
            || (node.is("security_manager") && node.revision != entry.revision)) {
            RSRelay.invalidateCrafting();
            relayDirty = true;
        }
        // A moved disk or rotated cable may no longer be reachable even within the current server tick.
        // Marking only genuine port edits avoids rebuilding the graph on every interface inventory change.
        if (entry.facing != node.facing || entry.color != node.color
            || (node.is("network_transmitter") && node.revision != entry.revision)
            || (node.is("relay") && entry.relayThrough != (RSRelay.through(node) && node.enabled()))) {
            GRAPH.invalidate(node.network);
        }
        CHANGED.add(entry);
    }

    public static void remove(RSNode node) {
        if (node == null || node.getWorldObj() == null || node.getWorldObj().isRemote) return;
        NetworkEntry entry = GRAPH.entry(node);
        if (entry == null) return;
        GRAPH.remove(entry);
        CHANGED.remove(entry);
        ACTIVATION.remove(entry);
        REDSTONE.remove(entry);
        detach(entry);
        node.network = null;
        node.active = false;
    }

    public static void unload(World world) {
        if (world == null || world.isRemote) return;
        // DimensionManager can unload a world before World.updateEntities drains its deferred tile list.
        // Close crafting leases and energy registrations as well as removing the graph memberships.
        for (NetworkEntry entry : new ArrayList<>(GRAPH.entries())) {
            if (entry.position.world() == world) entry.node.disconnect();
        }
    }

    public static void clear() {
        RSRelay.clear();
        for (NetworkEntry entry : new ArrayList<>(GRAPH.entries())) {
            detach(entry);
            entry.node.network = null;
            entry.node.active = false;
        }
        GRAPH.clear();
        CHANGED.clear();
        ACTIVATION.clear();
        REDSTONE.clear();
        EXTERNAL.clear();
        RSExternal.clear();
        relayDirty = false;
        ticks = 0;
    }

    /** Exactly one payment pass per server tick, even for networks spanning multiple worlds. */
    public static void tick() {
        ticks++;
        for (NetworkEntry entry : REDSTONE) {
            if (entry.enabled != entry.node.enabled()) CHANGED.add(entry);
        }
        if (!CHANGED.isEmpty()) {
            Collection<NetworkEntry> pending = new ArrayList<>(CHANGED);
            CHANGED.clear();
            for (NetworkEntry entry : pending) {
                if (GRAPH.entry(entry.node) == entry) refresh(entry);
            }
        }
        if (GRAPH.rebuild(ACTIVATION) || relayDirty) {
            relayDirty = false;
            RSRelay.prepare(GRAPH.networks());
            while (GRAPH.revokeLinks(ACTIVATION)) RSRelay.prepare(GRAPH.networks());
            RSAccess.commit();
            for (RSNetwork network : GRAPH.networks()) network.relinkPower();
        }
        for (RSNetwork network : RSRelay.order(GRAPH.networks())) {
            if (network.power()) {
                for (RSNode node : network.nodes()) {
                    NetworkEntry entry = GRAPH.entry(node);
                    if (entry != null) ACTIVATION.add(entry);
                }
            }
        }
        if (!ACTIVATION.isEmpty()) updateActiveNodes();
        RSStorage.retryMounts();
        GRAPH.updateLinkIndicators();
        RSRelay.tick();
        if (!EXTERNAL.isEmpty()) {
            for (NetworkEntry entry : new ArrayList<>(EXTERNAL)) {
                if (entry.mounted && entry.node.online()) RSExternal.tick(entry.node);
            }
        }
    }

    private static void refresh(NetworkEntry entry) {
        RSNode node = entry.node;
        if (node.isInvalid()) {
            remove(node);
            return;
        }
        if (node.redstone == 0) REDSTONE.remove(entry);
        else REDSTONE.add(entry);
        boolean enabled = node.enabled();
        boolean through = node.is("relay") && enabled && RSRelay.through(node);
        boolean ports = node.facing != entry.facing || node.color != entry.color || through != entry.relayThrough;
        if (ports) GRAPH.portsChanged(entry);
        if (node.network != null && RSContent.isController(node.id) && entry.enabled != enabled)
            node.network.relinkPower();
        if (node.is("security_manager") && entry.revision != node.revision) RSAccess.changed(node);
        if (node.is("network_receiver") && node.network != null && enabled && !entry.enabled) GRAPH.receiverAvailable();
        if (node.is("network_transmitter") && entry.revision != node.revision) entry.retryAfter = 0;
        if (node.is("security_manager")
            || (node.is("relay") && (ports || entry.revision != node.revision || enabled != entry.enabled))) {
            relayDirty = true;
        }
        long cost = enabled ? RSEnergy.usage(node) : 0;
        if (node.network != null && (cost != entry.usage || enabled != entry.enabled
            || (node.is("autocrafter") && entry.revision != node.revision))) {
            node.network.changed(cost - entry.usage);
        }
        entry.remount |= entry.mounted && (ports || entry.revision != node.revision);
        entry.revision = node.revision;
        entry.color = node.color;
        entry.facing = node.facing;
        entry.relayThrough = through;
        entry.enabled = enabled;
        entry.usage = cost;
        ACTIVATION.add(entry);
    }

    private static void updateActiveNodes() {
        Collection<NetworkEntry> pending = new ArrayList<>(ACTIVATION);
        ACTIVATION.clear();
        for (NetworkEntry entry : pending) {
            RSNode node = entry.node;
            if (GRAPH.entry(node) != entry) continue;
            boolean active = entry.enabled && node.network != null && node.network.online();
            if (!active && node.active && !entry.reassigned && RSCrafting.host(node)) RSCrafting.detach(node);
            if (entry.mounted && (!active || entry.remount)) unmount(entry);
            entry.remount = false;
            boolean update = node.active != active;
            entry.reassigned |= update;
            node.active = active;
            if (!active && node.is("storage_monitor") && node.displayAmount != 0) {
                node.displayAmount = 0;
                update = true;
            }
            if (update) node.sync();
        }
        for (NetworkEntry entry : pending) {
            RSNode node = entry.node;
            if (entry.mounted || GRAPH.entry(node) != entry || !node.online()) continue;
            if (node.is("disk_drive") || node.is("disk_interface") || RSContent.isStorageBlock(node.id)) {
                RSStorage.mount(node.network, node);
                entry.mounted = true;
            } else if (node.is("external_storage")) {
                RSExternal.mount(node.network, node);
                EXTERNAL.add(entry);
                entry.mounted = true;
            }
        }
        for (NetworkEntry entry : pending) {
            if (!entry.reassigned || GRAPH.entry(entry.node) != entry) continue;
            entry.reassigned = false;
            if (entry.node.online() && RSCrafting.host(entry.node)) RSCrafting.attach(entry.node);
        }
    }

    static void detach(NetworkEntry entry) {
        RSNode node = entry.node;
        if (node.active && !entry.reassigned && RSCrafting.host(node)) RSCrafting.detach(node);
        entry.reassigned = true;
        if (entry.mounted) unmount(entry);
    }

    private static void unmount(NetworkEntry entry) {
        RSNode node = entry.node;
        entry.mounted = false;
        if (node.is("external_storage")) {
            EXTERNAL.remove(entry);
            RSExternal.unmount(node.network, node);
        } else {
            RSStorage.unmount(node.network, node);
        }
    }
}
