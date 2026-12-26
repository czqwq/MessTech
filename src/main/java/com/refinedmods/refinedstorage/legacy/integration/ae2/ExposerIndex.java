package com.refinedmods.refinedstorage.legacy.integration.ae2;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSKey;

/** A projection of item counts for one storage bus. RS remains the only owner of the actual contents. */
final class ExposerIndex {

    private final Map<RSKey, Long> counts = new HashMap<>();
    private final Map<RSKey, Long> changes = new HashMap<>();
    private final Set<RSKey> dirty = new HashSet<>();
    private RootStorage root;
    private long topology;
    private boolean extractableOnly;
    private boolean refreshing;

    void changed(ExposerNetwork source, RSKey key) {
        if (root != null && ExposerNetwork.of(root) == source) dirty.add(key);
    }

    void invalidate() {
        root = null;
        dirty.addAll(counts.keySet());
    }

    /** Queries see current quantities immediately. onTick still has to publish their deltas to ME listeners. */
    Map<RSKey, Long> refresh(RootStorage storage, long version, boolean onlyExtractable) {
        if (refreshing || (storage != null && ExposerNetwork.of(storage)
            .transferring())) return counts;
        if (storage != root || version != topology || onlyExtractable != extractableOnly) {
            root = storage;
            topology = version;
            extractableOnly = onlyExtractable;
            dirty.addAll(counts.keySet());
            if (root != null) {
                for (ResourceAmount entry : root.getAll()) {
                    if (entry.resource() instanceof RSKey key && !key.isFluid()) dirty.add(key);
                }
            }
        }
        if (dirty.isEmpty()) return counts;
        refreshing = true;
        try {
            // A Forge inventory can send another change notification even during a simulated extraction.
            RSKey[] batch = dirty.toArray(new RSKey[0]);
            dirty.clear();
            for (RSKey key : batch) {
                long before = counts.getOrDefault(key, 0L);
                long after = root == null ? 0 : root.get(key);
                if (after > 0 && extractableOnly) {
                    after = ExposerNetwork.of(root)
                        .transfer(root, key, after, false, Action.SIMULATE);
                }
                if (before == after) continue;
                if (after == 0) counts.remove(key);
                else counts.put(key, after);
                if (changes.merge(key, after - before, Long::sum) == 0) changes.remove(key);
            }
        } finally {
            refreshing = false;
        }
        return counts;
    }

    Map<RSKey, Long> drain() {
        if (changes.isEmpty()) return Collections.emptyMap();
        Map<RSKey, Long> result = new HashMap<>(changes);
        changes.clear();
        return result;
    }

    void reported(RSKey key, long delta) {
        if (changes.merge(key, -delta, Long::sum) == 0) changes.remove(key);
    }
}
