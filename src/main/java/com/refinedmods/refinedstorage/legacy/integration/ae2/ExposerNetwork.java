package com.refinedmods.refinedstorage.legacy.integration.ae2;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceList.OperationResult;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.api.storage.root.RootStorageListener;
import com.refinedmods.refinedstorage.legacy.RSKey;

import appeng.api.networking.IGrid;

/**
 * One listener per RS root. A bus can discard its cached handler without calling removeListener.
 * Neither a discarded handler nor a detached grid may be kept alive by the RS network.
 */
final class ExposerNetwork implements RootStorageListener {

    private static final Map<RootStorage, ExposerNetwork> NETWORKS = new WeakHashMap<>();

    private final Map<IGrid, WeakReference<ExposerMonitor>> readers = new WeakHashMap<>();
    private final Map<IGrid, WeakReference<ExposerMonitor>> writers = new WeakHashMap<>();
    private boolean transferring;

    static ExposerNetwork of(RootStorage storage) {
        return NETWORKS.computeIfAbsent(storage, root -> {
            ExposerNetwork network = new ExposerNetwork();
            root.addListener(network);
            return network;
        });
    }

    /** Publish the same inventory only once per ME grid, including during simulated extraction or insertion. */
    boolean claim(ExposerMonitor monitor, RootStorage storage, IGrid grid, boolean insert) {
        Map<IGrid, WeakReference<ExposerMonitor>> ports = insert ? writers : readers;
        WeakReference<ExposerMonitor> reference = ports.get(grid);
        ExposerMonitor previous = reference == null ? null : reference.get();
        if (previous == monitor) return true;
        if (previous != null && previous.connectedGrid(insert) == grid && previous.storage() == storage) return false;
        if (previous != null && !insert) previous.invalidateIndex();
        ports.put(grid, new WeakReference<>(monitor));
        return true;
    }

    @Override
    public void changed(OperationResult change) {
        if (!(change.resource() instanceof RSKey key) || key.isFluid()) return;
        // Never call AE back while RS is iterating its storage listeners or moving a disk between roots.
        for (WeakReference<ExposerMonitor> reference : readers.values()) {
            ExposerMonitor reader = reference.get();
            if (reader != null) reader.changed(this, key);
        }
    }

    boolean transferring() {
        return transferring;
    }

    long transfer(RootStorage storage, RSKey key, long amount, boolean insert, Action action) {
        // An external inventory can itself forward a request to an ME grid on another face of this network.
        if (transferring || key == null || key.isFluid() || amount <= 0) return 0;
        transferring = true;
        try {
            return insert ? storage.insert(key, amount, action, Actor.EMPTY)
                : storage.extract(key, amount, action, Actor.EMPTY);
        } finally {
            transferring = false;
        }
    }
}
