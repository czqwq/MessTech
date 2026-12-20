package com.refinedmods.refinedstorage.api.network.node.grid;

import org.jetbrains.annotations.Nullable;

import com.refinedmods.refinedstorage.api.autocrafting.status.TaskStatusListener;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.tracked.TrackedResource;

/**
 * A grid listener.
 */
public interface GridWatcher extends TaskStatusListener {

    /**
     * Called when the activeness state of the grid has changed.
     *
     * @param newActive the new activeness state
     */
    void onActiveChanged(boolean newActive);

    /**
     * Called when a resource is changed.
     *
     * @param resource        the resource
     * @param change          the changed amount
     * @param trackedResource the tracked resource, if present
     */
    void onChanged(ResourceKey resource, long change, @Nullable TrackedResource trackedResource);

    /**
     * Usually called when the grid network has been changed.
     */
    void invalidate();
}
