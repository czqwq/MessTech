package com.refinedmods.refinedstorage.api.autocrafting.status;

import com.refinedmods.refinedstorage.api.autocrafting.task.TaskId;

import java.util.List;

public interface TaskStatusProvider {
    List<TaskStatus> getStatuses();

    void addListener(TaskStatusListener listener);

    void removeListener(TaskStatusListener listener);

    void cancel(TaskId taskId);

    void cancelAll();
}
