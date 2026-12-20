package com.refinedmods.refinedstorage.api.autocrafting.preview;

import com.refinedmods.refinedstorage.api.resource.ResourceKey;

public record PreviewItem(ResourceKey resource, long available, long missing, long toCraft) {
}
