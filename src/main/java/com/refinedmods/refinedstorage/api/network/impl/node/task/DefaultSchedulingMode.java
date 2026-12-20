package com.refinedmods.refinedstorage.api.network.impl.node.task;

import java.util.List;

import com.refinedmods.refinedstorage.api.network.node.SchedulingMode;

public class DefaultSchedulingMode implements SchedulingMode {

    @Override
    public void execute(final List<? extends ScheduledTask> tasks) {
        for (final ScheduledTask task : tasks) {
            if (task.run()) {
                return;
            }
        }
    }
}
