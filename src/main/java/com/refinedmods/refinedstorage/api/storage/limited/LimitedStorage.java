package com.refinedmods.refinedstorage.api.storage.limited;

import com.refinedmods.refinedstorage.api.storage.Storage;

public interface LimitedStorage extends Storage {

    long getCapacity();
}
