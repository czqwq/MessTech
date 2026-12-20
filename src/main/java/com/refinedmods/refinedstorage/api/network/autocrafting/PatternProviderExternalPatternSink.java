package com.refinedmods.refinedstorage.api.network.autocrafting;

import java.util.Collection;

import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSink;
import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;

@FunctionalInterface
public interface PatternProviderExternalPatternSink {

    ExternalPatternSink.Result insertAll(Collection<ResourceAmount> resources, Action action);
}
