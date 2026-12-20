package com.refinedmods.refinedstorage.api.resource.list.listenable;

import com.refinedmods.refinedstorage.api.resource.list.MutableResourceList;

/**
 * A listener for resource list operations. Can be used on a {@link ListenableResourceList}.
 */
@FunctionalInterface
public interface ResourceListListener {

    /**
     * Called when a list operation has occurred.
     *
     * @param change the change
     */
    void changed(MutableResourceList.OperationResult change);
}
