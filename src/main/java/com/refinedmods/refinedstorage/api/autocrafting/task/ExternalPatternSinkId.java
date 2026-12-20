package com.refinedmods.refinedstorage.api.autocrafting.task;

import java.util.UUID;

public record ExternalPatternSinkId(UUID id) {

    public static ExternalPatternSinkId create() {
        return new ExternalPatternSinkId(UUID.randomUUID());
    }
}
