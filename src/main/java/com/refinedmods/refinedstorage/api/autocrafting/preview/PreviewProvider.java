package com.refinedmods.refinedstorage.api.autocrafting.preview;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import com.refinedmods.refinedstorage.api.autocrafting.calculation.CancellationToken;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskId;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;

public interface PreviewProvider {

    CompletableFuture<Optional<Preview>> getPreview(ResourceKey resource, long amount,
        CancellationToken cancellationToken);

    CompletableFuture<Optional<TreePreview>> getTreePreview(ResourceKey resource, long amount,
        CancellationToken cancellationToken);

    CompletableFuture<Long> getMaxAmount(ResourceKey resource, CancellationToken cancellationToken);

    Optional<TaskId> startTask(ResourceKey resource, long amount, Actor actor, boolean notify,
        CancellationToken cancellationToken);
}
