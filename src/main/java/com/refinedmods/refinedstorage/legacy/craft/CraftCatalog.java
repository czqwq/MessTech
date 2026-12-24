package com.refinedmods.refinedstorage.legacy.craft;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.item.ItemStack;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.autocrafting.PatternLayout;
import com.refinedmods.refinedstorage.api.autocrafting.PatternRepositoryImpl;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.network.RSNetwork;
import com.refinedmods.refinedstorage.legacy.relay.RSRelay;

/** Server-side, derived from the current patterns. Only a changed slot runs the workbench recipe lookup. */
final class CraftCatalog {

    private static final Map<RSNetwork, CraftCatalog> NETWORKS = new IdentityHashMap<>();
    private static final Map<RSNode, Slots> SLOTS = new IdentityHashMap<>();
    private static final Comparator<RSNode> ORDER = Comparator.comparingInt((RSNode n) -> n.priority)
        .reversed()
        .thenComparingInt(n -> n.getWorldObj().provider.dimensionId)
        .thenComparingInt(n -> n.xCoord)
        .thenComparingInt(n -> n.yCoord)
        .thenComparingInt(n -> n.zCoord);

    final PatternRepositoryImpl patterns = new PatternRepositoryImpl();
    private final Map<Pattern, RSNode> owners = new HashMap<>();
    private final Map<PatternLayout, List<RSNode>> providers = new HashMap<>();
    private final Set<RSKey> outputs = new LinkedHashSet<>();
    private final Map<RSNetwork, Long> versions = new IdentityHashMap<>();
    private final long relayRevision = RSRelay.craftingRevision();

    private CraftCatalog(RSNetwork network) {
        List<RSNode> nodes = new ArrayList<>();
        gather(network, nodes);
        for (RSNetwork input : RSRelay.craftingInputs(network)) {
            gather(input, nodes);
        }
        nodes.sort(ORDER);
        Map<UUID, PatternLayout> identities = new HashMap<>();
        for (RSNode node : nodes) {
            for (Pattern pattern : SLOTS.computeIfAbsent(node, n -> new Slots(n.slots()))
                .read(node)) {
                if (pattern == null) continue;
                if (node.network != network && !RSRelay.passesPattern(network, node.network, pattern)) continue;
                // Saved deliveries refer to a pattern by UUID. Never plan two different layouts under one id.
                PatternLayout previous = identities.putIfAbsent(pattern.id(), pattern.layout());
                if (previous != null && !previous.equals(pattern.layout())) continue;
                owners.putIfAbsent(pattern, node);
                List<RSNode> locations = providers.computeIfAbsent(pattern.layout(), ignored -> new ArrayList<>());
                // Replicas add machine throughput, not more calculation branches. ORDER puts the preferred
                // provider first. All equivalent machines remain eligible for delivery and task recovery.
                if (locations.isEmpty()) {
                    patterns.add(pattern, node.priority);
                    for (ResourceAmount output : pattern.layout()
                        .outputs()) outputs.add((RSKey) output.resource());
                }
                if (locations.isEmpty() || locations.get(locations.size() - 1) != node) locations.add(node);
            }
        }
    }

    private void gather(RSNetwork source, List<RSNode> nodes) {
        versions.put(source, source.topologyRevision());
        if (!source.online()) return;
        for (RSNode node : source.autocrafters()) {
            if (node.online() && node.network == source) nodes.add(node);
        }
    }

    private boolean current() {
        if (relayRevision != RSRelay.craftingRevision()) return false;
        for (Map.Entry<RSNetwork, Long> entry : versions.entrySet()) {
            if (entry.getKey()
                .topologyRevision() != entry.getValue()) return false;
        }
        return true;
    }

    static CraftCatalog get(RSNetwork network) {
        CraftCatalog index = NETWORKS.get(network);
        if (index == null || !index.current()) {
            index = new CraftCatalog(network);
            // Controllerless networks can vanish without an autocrafter unload. Do not retain these endpoints.
            if (network.controller() != null || !network.autocrafters()
                .isEmpty()) NETWORKS.put(network, index);
        }
        return index;
    }

    static void invalidate(RSNode node) {
        if (node.network != null) NETWORKS.entrySet()
            .removeIf(e -> e.getValue().versions.containsKey(node.network));
    }

    static void remove(RSNode node) {
        SLOTS.remove(node);
    }

    static void clear() {
        NETWORKS.clear();
        SLOTS.clear();
    }

    Collection<RSKey> outputs() {
        return Collections.unmodifiableSet(outputs);
    }

    List<RSNode> forLayout(PatternLayout layout) {
        return providers.getOrDefault(layout, Collections.emptyList());
    }

    RSNode provider(Pattern pattern) {
        RSNode preferred = owners.get(pattern);
        if (preferred != null && preferred.online()) return preferred;
        // An equivalent re-encoded pattern can resume an interrupted task, but never a changed recipe.
        for (RSNode candidate : forLayout(pattern.layout())) {
            if (candidate.online()) return candidate;
        }
        return null;
    }

    private static final class Slots {

        private final ItemStack[] stacks;
        private final Pattern[] patterns;
        private long revision = Long.MIN_VALUE;

        Slots(int size) {
            stacks = new ItemStack[size];
            patterns = new Pattern[size];
        }

        Pattern[] read(RSNode node) {
            if (revision == node.revision) return patterns;
            revision = node.revision;
            for (int i = 0; i < stacks.length; i++) {
                ItemStack stack = node.getStackInSlot(i);
                if (ItemStack.areItemStacksEqual(stacks[i], stack)) continue;
                stacks[i] = stack == null ? null : stack.copy();
                patterns[i] = null;
                if (stack == null) continue;
                try {
                    patterns[i] = RSPattern.decode(stack, node.getWorldObj());
                } catch (RuntimeException e) {
                    RefinedStorage.LOG.warn("Cannot decode pattern in autocrafter slot {}", i, e);
                }
            }
            return patterns;
        }
    }
}
