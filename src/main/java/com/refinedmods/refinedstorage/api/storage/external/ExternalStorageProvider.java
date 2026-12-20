package com.refinedmods.refinedstorage.api.storage.external;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.storage.ExtractableStorage;
import com.refinedmods.refinedstorage.api.storage.InsertableStorage;

import java.util.Iterator;

public interface ExternalStorageProvider extends InsertableStorage, ExtractableStorage {
    Iterator<ResourceAmount> iterator();
}
