package com.refinedmods.refinedstorage.api.storage.external;

import java.util.Iterator;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.storage.ExtractableStorage;
import com.refinedmods.refinedstorage.api.storage.InsertableStorage;

public interface ExternalStorageProvider extends InsertableStorage, ExtractableStorage {

    Iterator<ResourceAmount> iterator();
}
