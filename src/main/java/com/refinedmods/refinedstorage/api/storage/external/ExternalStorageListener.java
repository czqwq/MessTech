package com.refinedmods.refinedstorage.api.storage.external;

import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;

public interface ExternalStorageListener {

    void beforeDetectChanges(ResourceKey resource, Actor actor);
}
