package com.refinedmods.refinedstorage.api.autocrafting.task;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;

public interface TaskListener {
    TaskListener EMPTY = (pattern, sinkId) -> {
    };

    void receivedExternalIteration(Pattern pattern, ExternalPatternSinkId sinkId);
}
