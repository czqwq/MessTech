package com.refinedmods.refinedstorage.api.autocrafting.status;

import com.refinedmods.refinedstorage.api.autocrafting.task.TaskId;

public interface TaskStatusListener {

    void taskStatusChanged(TaskStatus status);

    void taskRemoved(TaskId id);

    void taskAdded(TaskStatus status);
}
