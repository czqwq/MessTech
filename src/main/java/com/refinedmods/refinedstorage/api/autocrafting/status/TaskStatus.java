package com.refinedmods.refinedstorage.api.autocrafting.status;

import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSinkDetails;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskId;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskState;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;

import java.util.List;

import org.jetbrains.annotations.Nullable;

public record TaskStatus(TaskInfo info, TaskState state, double percentageCompleted, List<Item> items) {
    public record TaskInfo(TaskId id, ResourceKey resource, long amount, long startTime) {
    }

    public record Item(
        ResourceKey resource,
        ItemType type,
        @Nullable ExternalPatternSinkDetails details,
        long stored,
        long extracting,
        long processing,
        long scheduled,
        long crafting
    ) {
    }

    public enum ItemType {
        NORMAL,
        REJECTED,
        NONE_FOUND,
        LOCKED
    }
}
