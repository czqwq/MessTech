package com.refinedmods.refinedstorage.legacy.relay;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import net.minecraft.nbt.NBTTagCompound;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.AccessMode;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.network.RSNetwork;
import com.refinedmods.refinedstorage.legacy.network.RSNetworks;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

/**
 * The relay tile belongs to its five input faces. In through mode the network builder connects the sixth face
 * as well. In isolated mode this class publishes selected input components to the network on that sixth face.
 * The graph is rebuilt on the logical server only. No links or remote tile references enter the save file.
 */
public final class RSRelay {

    private enum Channel {

        ENERGY("passEnergy"),
        SECURITY("passSecurity"),
        STORAGE("passStorage"),
        CRAFTING("passAutocrafting");

        final String key;

        Channel(String key) {
            this.key = key;
        }
    }

    private record Filter(List<RSKey> keys, boolean blacklist, boolean fuzzy) implements Predicate<ResourceKey> {

        static Filter capture(RSNode node) {
            List<RSKey> keys = new ArrayList<>();
            for (RSKey key : node.filters) {
                if (key != null) keys.add(key);
            }
            return new Filter(
                keys,
                !node.config.hasKey("blacklist") || node.config.getBoolean("blacklist"),
                node.config.getBoolean("fuzzy"));
        }

        @Override
        public boolean test(ResourceKey resource) {
            if (!(resource instanceof RSKey key)) return false;
            for (RSKey candidate : keys) {
                if (candidate.matches(key, fuzzy)) return !blacklist;
            }
            // A relay's empty allowlist blocks everything, unlike the default device filter.
            return blacklist;
        }

        boolean allows(Pattern pattern) {
            for (ResourceAmount output : pattern.layout()
                .outputs()) {
                if (test(output.resource())) return true;
            }
            return false;
        }
    }

    /** A route survives unrelated topology updates but cannot outlive its own settings or endpoints. */
    private record Export(RSNode relay, RSNetwork input, RSNetwork output, long revision)
        implements RelayStorage.Permit {

        private boolean authorized(Permission permission) {
            return relay.revision == revision && relay.network == input
                && output.online()
                && RSNetworks.exporting(relay)
                && RSAccess.authorizes(relay, relay.owner, permission);
        }

        @Override
        public boolean allows(boolean inserting) {
            return authorized(inserting ? Permission.INSERT : Permission.EXTRACT);
        }
    }

    private static final class Link {

        final RSNode relay;
        final RSNetwork input;
        final RSNetwork output;
        final EnumSet<Channel> channels = EnumSet.noneOf(Channel.class);
        final Filter filter;
        final Export export;
        boolean active;

        Link(RSNode relay, RSNetwork input, RSNetwork output) {
            this.relay = relay;
            this.input = input;
            this.output = output;
            export = new Export(relay, input, output, relay.revision);
            for (Channel channel : Channel.values()) {
                if (relay.config.getBoolean(channel.key)) channels.add(channel);
            }
            if (!RSEnergy.required()) channels.remove(Channel.ENERGY);
            filter = Filter.capture(relay);
        }
    }

    private static final List<Link> LINKS = new ArrayList<>();
    private static final Map<RSNetwork, List<Link>> INCOMING = new HashMap<>();
    private static final Map<RSNetwork, List<RSNetwork>> ENERGY_INPUTS = new HashMap<>();
    private static final Map<RSNetwork, List<RSNetwork>> SECURITY_INPUTS = new HashMap<>();
    private static final Map<RSNetwork, List<RSNetwork>> CRAFTING_INPUTS = new HashMap<>();
    private static final Map<RSNetwork, List<Link>> CRAFTING_EDGES = new HashMap<>();
    private static final RelayRoutes.Mounts STORAGE = new RelayRoutes.Mounts();
    private static List<RSNetwork> energyOrder = Collections.emptyList();
    private static List<RSNetwork> storageOrder = Collections.emptyList();
    private static List<RSNetwork> craftingOrder = Collections.emptyList();
    private static long craftingRevision;
    private static boolean dirty;

    private RSRelay() {}

    public static boolean through(RSNode relay) {
        return !relay.config.getBoolean("isolated");
    }

    /** Called after assigning physical networks and before charging for the tick. */
    public static void prepare(Collection<RSNetwork> networks) {
        LINKS.clear();
        INCOMING.clear();
        ENERGY_INPUTS.clear();
        Set<RSNetwork> present = new HashSet<>(networks);
        for (RSNetwork input : networks) {
            for (RSNode node : input.relays()) {
                if (through(node) || !node.enabled() || node.isInvalid()) continue;
                if (!(node.target() instanceof RSNode target) || !present.contains(target.network)
                    || target.network == input
                    || !RSNetworks.connects(node, node.direction(), target)) continue;
                // Two output faces touching do not grant either tile access to the other's input.
                if (target.is("relay") && target.direction() == node.direction()
                    .getOpposite() && (!through(target) || !target.enabled())) continue;
                Link link = new Link(node, input, target.network);
                if (!link.channels.isEmpty()) LINKS.add(link);
            }
        }
        energyOrder = pruneCycles(networks, Channel.ENERGY);
        List<RSNetwork> securityOrder = pruneCycles(networks, Channel.SECURITY);
        storageOrder = pruneCycles(networks, Channel.STORAGE);
        craftingOrder = pruneCycles(networks, Channel.CRAFTING);
        LINKS.removeIf(link -> link.channels.isEmpty());
        Map<RSNetwork, List<Link>> security = new HashMap<>();
        if (LINKS.stream()
            .anyMatch(link -> !link.channels.contains(Channel.ENERGY))) {
            RelayGraph<RSNetwork> billing = new RelayGraph<>();
            for (Link link : LINKS) billing.connect(link.input, link.output);
            energyOrder = billing.paymentOrder(energyOrder);
        }
        for (Link link : LINKS) {
            INCOMING.computeIfAbsent(link.output, ignored -> new ArrayList<>())
                .add(link);
            if (link.channels.contains(Channel.ENERGY)) {
                List<RSNetwork> inputs = ENERGY_INPUTS.computeIfAbsent(link.output, ignored -> new ArrayList<>());
                if (!inputs.contains(link.input)) inputs.add(link.input);
            }
            if (link.channels.contains(Channel.SECURITY)) {
                security.computeIfAbsent(link.output, ignored -> new ArrayList<>())
                    .add(link);
            }
        }
        // A power failure must not grant build or configuration access. Refresh a detached manager's
        // persisted policy before evaluating any downstream relays in the same topology update.
        Set<RSNetwork> previous = new HashSet<>(SECURITY_INPUTS.keySet());
        SECURITY_INPUTS.clear();
        for (RSNetwork output : securityOrder) {
            indexInputs(SECURITY_INPUTS, security, output, RSAccess::protectedLocally);
            if (previous.contains(output) || SECURITY_INPUTS.containsKey(output)) RSAccess.relayed(output);
        }
        dirty = true;
    }

    private static List<RSNetwork> pruneCycles(Collection<RSNetwork> networks, Channel channel) {
        RelayGraph<RSNetwork> graph = new RelayGraph<>();
        for (Link link : LINKS) {
            if (link.channels.contains(channel)) graph.connect(link.input, link.output);
        }
        List<RSNetwork> order = graph.sort(networks);
        for (Link link : LINKS) {
            if (!link.channels.contains(channel) || !graph.cyclic(link.input, link.output)) continue;
            link.channels.remove(channel);
            if (channel == Channel.SECURITY) {
                // Blocking a cyclic security path must not silently turn a protected export into a public one.
                link.channels.remove(Channel.STORAGE);
                link.channels.remove(Channel.CRAFTING);
            }
        }
        return order;
    }

    public static List<RSNetwork> order(Collection<RSNetwork> networks) {
        if (energyOrder.size() != networks.size()) prepare(networks);
        return energyOrder;
    }

    /** Direct suppliers only. The power scheduler accounts for upstream controllers once for a shared supply. */
    public static List<RSNetwork> energyInputs(RSNetwork output) {
        return ENERGY_INPUTS.getOrDefault(output, Collections.emptyList());
    }

    public static long overhead(RSNetwork output) {
        long cost = 0;
        for (Link link : INCOMING.getOrDefault(output, Collections.emptyList())) {
            if (link.input.online()) cost += RSEnergy.relayOutputUsage();
        }
        return cost;
    }

    /** After power resolution, propagate settings only when the graph or a participating network changed. */
    public static void tick() {
        for (Link link : LINKS) {
            boolean active = link.input.online() && link.output.online()
                && link.relay.active
                && !link.relay.isInvalid();
            if (active == link.active) continue;
            link.active = active;
            dirty = true;
        }
        if (!dirty) return;
        dirty = false;
        CRAFTING_EDGES.clear();
        for (Link link : LINKS) {
            if (link.active && link.channels.contains(Channel.CRAFTING) && link.export.authorized(Permission.CRAFT)) {
                CRAFTING_EDGES.computeIfAbsent(link.output, ignored -> new ArrayList<>())
                    .add(link);
            }
        }
        CRAFTING_INPUTS.clear();
        if (!CRAFTING_EDGES.isEmpty()) {
            for (RSNetwork output : craftingOrder) {
                indexInputs(
                    CRAFTING_INPUTS,
                    CRAFTING_EDGES,
                    output,
                    network -> !network.autocrafters()
                        .isEmpty());
            }
        }
        craftingRevision++;
        reconcileStorage();
    }

    private static void indexInputs(Map<RSNetwork, List<RSNetwork>> index, Map<RSNetwork, List<Link>> edges,
        RSNetwork output, Predicate<RSNetwork> provides) {
        List<Link> incoming = edges.get(output);
        if (incoming == null) return;
        // A chain of otherwise empty networks should not build a quadratic list of every intermediate cable.
        Set<RSNetwork> inputs = new LinkedHashSet<>();
        for (Link link : incoming) {
            if (provides.test(link.input)) inputs.add(link.input);
            inputs.addAll(index.getOrDefault(link.input, Collections.emptyList()));
        }
        if (!inputs.isEmpty()) index.put(output, Collections.unmodifiableList(new ArrayList<>(inputs)));
    }

    public static List<RSNetwork> securityInputs(RSNetwork output) {
        return SECURITY_INPUTS.getOrDefault(output, Collections.emptyList());
    }

    public static List<RSNetwork> craftingInputs(RSNetwork output) {
        return CRAFTING_INPUTS.getOrDefault(output, Collections.emptyList());
    }

    public static long craftingRevision() {
        return craftingRevision;
    }

    /** A cached catalog must not bypass a detached intermediate relay before the next network rebuild. */
    public static void invalidateCrafting() {
        if (!CRAFTING_EDGES.isEmpty()) craftingRevision++;
    }

    /** Every relay on a valid path must pass at least one of the pattern's outputs. */
    public static boolean passesPattern(RSNetwork output, RSNetwork input, Pattern pattern) {
        if (pattern == null || input == output || !CRAFTING_EDGES.containsKey(output)) return false;
        Set<RSNetwork> visited = new HashSet<>();
        Deque<RSNetwork> queue = new ArrayDeque<>();
        queue.add(output);
        while (!queue.isEmpty()) {
            for (Link link : CRAFTING_EDGES.getOrDefault(queue.remove(), Collections.emptyList())) {
                if (!link.filter.allows(pattern) || !link.export.authorized(Permission.CRAFT)) continue;
                if (link.input == input) return true;
                if (visited.add(link.input)) queue.add(link.input);
            }
        }
        return false;
    }

    /** Supply routes in source-first order, breaking priority ties by stable world position. */
    private static void reconcileStorage() {
        List<RelayStorage.Route> wanted = new ArrayList<>();
        for (RSNetwork output : storageOrder) {
            List<Link> links = INCOMING.get(output);
            if (links == null) continue;
            links.sort(
                Comparator.comparingInt((Link link) -> link.relay.getWorldObj().provider.dimensionId)
                    .thenComparingInt(link -> link.relay.xCoord)
                    .thenComparingInt(link -> link.relay.yCoord)
                    .thenComparingInt(link -> link.relay.zCoord));
            for (Link link : links) {
                if (!link.active || !link.channels.contains(Channel.STORAGE)) continue;
                AccessMode access = access(link.relay);
                if (access == null) continue;
                NBTTagCompound config = link.relay.config;
                int extract = config.hasKey("extractPriority") ? config.getInteger("extractPriority")
                    : link.relay.priority;
                wanted.add(
                    new RelayStorage.Route(
                        link.input.storage(),
                        output.storage(),
                        link.relay.priority,
                        extract,
                        access,
                        link.filter,
                        link.export));
            }
        }
        STORAGE.reconcile(wanted);
    }

    private static AccessMode access(RSNode relay) {
        int mode = relay.config.getInteger("access");
        boolean insert = (mode == 0 || mode == 1) && RSAccess.authorizes(relay, relay.owner, Permission.INSERT);
        boolean extract = (mode == 0 || mode == 2) && RSAccess.authorizes(relay, relay.owner, Permission.EXTRACT);
        if (insert) return extract ? AccessMode.INSERT_EXTRACT : AccessMode.INSERT;
        return extract ? AccessMode.EXTRACT : null;
    }

    public static void release(RSNetwork network) {
        STORAGE.release(network.storage());
        dirty = true;
    }

    public static void clear() {
        STORAGE.clear();
        LINKS.clear();
        INCOMING.clear();
        ENERGY_INPUTS.clear();
        SECURITY_INPUTS.clear();
        CRAFTING_EDGES.clear();
        CRAFTING_INPUTS.clear();
        energyOrder = Collections.emptyList();
        storageOrder = Collections.emptyList();
        craftingOrder = Collections.emptyList();
        craftingRevision = 0;
        dirty = false;
    }
}
