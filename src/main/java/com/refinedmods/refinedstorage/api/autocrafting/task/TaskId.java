package com.refinedmods.refinedstorage.api.autocrafting.task;

import java.util.UUID;

public record TaskId(UUID id) {

    public static TaskId create() {
        return new TaskId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return id.toString();
    }
}
