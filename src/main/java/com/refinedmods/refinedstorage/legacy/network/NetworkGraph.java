package com.refinedmods.refinedstorage.legacy.network;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraftforge.common.util.ForgeDirection;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.network.NetworkEntry.Position;
import com.refinedmods.refinedstorage.legacy.relay.RSRelay;
import com.refinedmods.refinedstorage.legacy.wireless.RSWireless;

/**
 * Coalesces block updates and chunk loads into one graph edit. A cable walk only sees registered tiles, so
 * crossing a chunk boundary cannot load it. Two different instances at the same position never share a mount.
 */
final class NetworkGraph {

    // Upstream NetworkTransmitterBlockEntity retries a failed network rebuild once every five seconds.
    private static final long LINK_RETRY_TICKS = 5 * 20L;

    private final Map<Position, NetworkEntry> positions = new HashMap<>();
    private final Map<RSNode, NetworkEntry> entries = new IdentityHashMap<>();
    private final Set<NetworkEntry> transmitters = new LinkedHashSet<>();
    private final Set<NetworkEntry> additions = new LinkedHashSet<>();
    private final Set<RSNetwork> rewired = new LinkedHashSet<>();
    private final Set<RSNetwork> splitting = new LinkedHashSet<>();
    private final Set<RSNetwork> networks = new LinkedHashSet<>();
    private final Collection<RSNetwork> view = Collections.unmodifiableSet(networks);
    private long receiverEpoch;

    Collection<RSNetwork> networks() {
        return view;
    }

    Collection<NetworkEntry> entries() {
        return entries.values();
    }

    NetworkEntry entry(RSNode node) {
        return entries.get(node);
    }

    NetworkEntry at(Position position) {
        return positions.get(position);
    }

    void register(NetworkEntry entry) {
        entries.put(entry.node, entry);
        positions.put(entry.position, entry);
        if (entry.node.is("network_transmitter")) transmitters.add(entry);
        additions.add(entry);
        portsChanged(entry);
    }

    void remove(NetworkEntry entry) {
        invalidate(entry.node.network);
        entries.remove(entry.node);
        positions.remove(entry.position);
        additions.remove(entry);
        transmitters.remove(entry);
        entry.disconnect();
    }

    /** Old incident edges may split the previous network. New edges can also touch another network. */
    void portsChanged(NetworkEntry entry) {
        invalidate(entry.node.network);
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            NetworkEntry neighbor = positions.get(entry.position.offset(side));
            if (neighbor != null && RSNetworks.joined(entry.node, side, neighbor.node)) {
                // The old component of the changed node may split, but the newly contacted neighbor
                // can only gain edges. Its existing remote routes still have their original source.
                rewire(neighbor.node.network);
            }
        }
    }

    void invalidate(RSNetwork network) {
        if (network != null) splitting.add(network);
        rewire(network);
    }

    private void rewire(RSNetwork network) {
        if (network != null && rewired.add(network)) network.invalidate();
    }

    /**
     * A remote edge can only originate at an active transmitter in an already powered source. Breaking an
     * existing route first removes its downstream links. This prevents a detached receiver chain powering its
     * old transmitters in reverse and lets new security managers take effect before reconnecting.
     */
    private void updateLinks() {
        if (transmitters.isEmpty()) return;
        List<Connection> candidates = null;
        for (NetworkEntry sender : transmitters) {
            // A mere cable extension should not tear down every remote branch and reconnect them one
            // per tick. The merged security policies are still checked by revokeLinks before mounting.
            if (sender.receiver != null && sender.enabled
                && sender.receiver.enabled
                && sender.node.active
                && rewired.contains(sender.node.network)
                && !splitting.contains(sender.node.network)) continue;
            NetworkEntry receiver = resolve(sender);
            if (sender.receiver == receiver) continue;
            if (sender.receiver != null) {
                invalidate(sender.node.network);
            } else if (receiver != null) {
                if (candidates == null) candidates = new ArrayList<>();
                candidates.add(new Connection(sender, receiver));
            }
        }
        disconnectRewired();
        if (candidates == null) return;
        candidates.sort((a, b) -> NetworkEntry.ORDER.compare(a.sender, b.sender));
        Set<RSNetwork> joining = new LinkedHashSet<>();
        for (Connection edge : candidates) {
            RSNetwork source = edge.sender.node.network;
            RSNetwork destination = edge.receiver.node.network;
            if (rewired.contains(source) || rewired.contains(destination)) continue;
            if (source != destination) {
                // Recheck permissions after a join before accepting another branch at either endpoint.
                if (joining.contains(source) || joining.contains(destination)) continue;
                joining.add(source);
                joining.add(destination);
            }
            edge.sender.receiver = edge.receiver;
            edge.receiver.senders.add(edge.sender);
        }
        rewired.addAll(joining);
    }

    private NetworkEntry resolve(NetworkEntry sender) {
        if (!sender.enabled || !sender.node.online()) {
            // A remote load can be larger than the local network can sustain. Rejoining every other tick
            // would repeatedly shut off the entire source, including unrelated local devices.
            if (sender.receiver != null && sender.node.network != null && sender.enabled && !sender.node.active) {
                defer(sender, false);
            }
            return null;
        }
        if (sender.retryAfter > RSNetworks.ticks()
            && (!sender.waitingForReceiver || sender.receiverEpoch == receiverEpoch)) return null;
        NetworkEntry receiver = entries.get(RSWireless.receiver(sender.node));
        if (receiver == null || receiver.senders == null || !receiver.enabled || receiver.node.network == null) {
            // Do not repeatedly decode cards and look up dimensions for an unloaded target. A newly
            // registered receiver wakes pending lookups as soon as its component has been assigned.
            defer(sender, true);
            return null;
        }
        sender.retryAfter = 0;
        sender.waitingForReceiver = false;
        return receiver;
    }

    private void defer(NetworkEntry sender, boolean waitingForReceiver) {
        sender.retryAfter = RSNetworks.ticks() + LINK_RETRY_TICKS;
        sender.receiverEpoch = receiverEpoch;
        sender.waitingForReceiver = waitingForReceiver;
    }

    void receiverAvailable() {
        receiverEpoch++;
    }

    /**
     * Re-evaluate the merged policies before charging or mounting sources. A newly connected security
     * manager or isolated relay can revoke an already linked transmitter's access. The rollback pass only
     * removes edges, so it cannot make a rejected route oscillate within this tick.
     */
    boolean revokeLinks(Set<NetworkEntry> activation) {
        boolean rejected = false;
        for (NetworkEntry sender : transmitters) {
            if (sender.receiver == null) continue;
            if (sender.enabled && sender.receiver.enabled
                && sender.node.network == sender.receiver.node.network
                && RSWireless.receiver(sender.node) == sender.receiver.node) continue;
            defer(sender, false);
            invalidate(sender.node.network);
            invalidate(sender.receiver.node.network);
            rejected = true;
        }
        if (!rejected) return false;
        disconnectRewired();
        return assign(activation);
    }

    private void disconnectRewired() {
        if (splitting.isEmpty()) return;
        for (NetworkEntry sender : transmitters) {
            if (splitting.contains(sender.node.network)) sender.disconnect();
        }
    }

    void updateLinkIndicators() {
        for (NetworkEntry entry : transmitters) {
            RSNode node = entry.node;
            boolean error = node.active && (entry.receiver == null || !entry.receiver.node.active
                || entry.receiver.node.network != node.network);
            if (node.linkError != error) {
                node.linkError = error;
                node.sync();
            }
        }
    }

    /** Keep a controller's network object across edits, including splits where its branch is visited last. */
    boolean rebuild(Set<NetworkEntry> activation) {
        updateLinks();
        return assign(activation);
    }

    private boolean assign(Set<NetworkEntry> activation) {
        if (rewired.isEmpty() && additions.isEmpty()) return false;
        Set<RSNetwork> previous = new LinkedHashSet<>(rewired);
        Set<NetworkEntry> pending = new LinkedHashSet<>();
        for (RSNetwork network : previous) {
            // The first controller may itself have been the cable joining the surviving branches.
            for (RSNode source : network.controllers()) {
                NetworkEntry controller = entries.get(source);
                if (controller != null) {
                    pending.add(controller);
                    break;
                }
            }
        }
        for (RSNetwork network : previous) {
            for (RSNode node : network.nodes()) {
                NetworkEntry member = entries.get(node);
                if (member != null) pending.add(member);
            }
        }
        for (NetworkEntry addition : additions) {
            if (addition.senders != null) receiverAvailable();
            pending.add(addition);
        }
        additions.clear();
        rewired.clear();
        splitting.clear();

        Set<RSNetwork> available = new LinkedHashSet<>(previous);
        List<Component> next = new ArrayList<>();
        while (!pending.isEmpty()) {
            NetworkEntry first = pending.iterator()
                .next();
            pending.remove(first);
            List<NetworkEntry> members = collect(first, pending);
            members.sort(NetworkEntry.ORDER);
            next.add(new Component(select(members, available), members));
        }

        // All old views are retired before mounting any new one. A disk changing owners in this pass must
        // never appear in both root storages, even transiently during a remote route change.
        for (RSNetwork old : previous) RSRelay.release(old);
        for (Component component : next) {
            for (NetworkEntry entry : component.members) {
                if (entry.node.network != null && entry.node.network != component.network) {
                    RSNetworks.detach(entry);
                }
            }
        }
        for (RSNetwork abandoned : available) {
            abandoned.assign(Collections.emptyList(), 0);
            networks.remove(abandoned);
        }
        for (Component component : next) {
            List<RSNode> nodes = new ArrayList<>(component.members.size());
            long usage = 0;
            for (NetworkEntry member : component.members) {
                nodes.add(member.node);
                usage += member.usage;
                activation.add(member);
            }
            component.network.assign(nodes, usage);
            networks.add(component.network);
        }
        return true;
    }

    private List<NetworkEntry> collect(NetworkEntry first, Set<NetworkEntry> pending) {
        Deque<NetworkEntry> queue = new ArrayDeque<>();
        queue.add(first);
        List<NetworkEntry> members = new ArrayList<>();
        while (!queue.isEmpty()) {
            NetworkEntry entry = queue.removeFirst();
            members.add(entry);
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                NetworkEntry neighbor = positions.get(entry.position.offset(side));
                if (neighbor != null && pending.contains(neighbor)
                    && RSNetworks.joined(entry.node, side, neighbor.node)) {
                    pending.remove(neighbor);
                    queue.addLast(neighbor);
                }
            }
            if (entry.receiver != null && pending.remove(entry.receiver)) queue.addLast(entry.receiver);
            if (entry.senders != null) {
                for (NetworkEntry sender : entry.senders) {
                    if (pending.remove(sender)) queue.addLast(sender);
                }
            }
        }
        return members;
    }

    private static RSNetwork select(List<NetworkEntry> members, Set<RSNetwork> available) {
        RSNetwork fallback = null;
        for (NetworkEntry member : members) {
            RSNetwork old = member.node.network;
            if (!available.contains(old)) continue;
            if (RSContent.isController(member.node.id)) {
                available.remove(old);
                return old;
            }
            if (fallback == null) fallback = old;
        }
        if (fallback == null) return new RSNetwork();
        available.remove(fallback);
        return fallback;
    }

    void clear() {
        for (RSNetwork network : networks) network.assign(Collections.emptyList(), 0);
        entries.clear();
        positions.clear();
        additions.clear();
        transmitters.clear();
        rewired.clear();
        splitting.clear();
        networks.clear();
        receiverEpoch = 0;
    }

    private record Connection(NetworkEntry sender, NetworkEntry receiver) {}

    private record Component(RSNetwork network, List<NetworkEntry> members) {}
}
