package com.refinedmods.refinedstorage.legacy.monitor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.refinedmods.refinedstorage.api.autocrafting.status.TaskStatus;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskId;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.craft.RSCrafting;
import com.refinedmods.refinedstorage.legacy.menu.RSContext;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;
import com.refinedmods.refinedstorage.legacy.wireless.RSWireless;

/** Match the upstream monitor's seven tasks and six rows of three resources, only sending the visible page. */
final class MonitorTasks {

    static final int TASKS = 7;
    static final int ROWS = 6;
    static final int COLUMNS = 3;

    private final MonitorContainer menu;
    private final RSContext context;
    private final Map<String, TaskId> visibleIds = new HashMap<>();
    private Set<TaskId> jobs = Collections.emptySet();
    private long generation;
    private TaskId selected;
    private int taskOffset;
    private int rowOffset;

    MonitorTasks(MonitorContainer menu) {
        this.menu = menu;
        this.context = menu.context;
    }

    void reset() {
        if (selected != null) ++generation;
        jobs = Collections.emptySet();
        visibleIds.clear();
        selected = null;
        taskOffset = rowOffset = 0;
    }

    void update(NBTTagCompound view) {
        List<TaskStatus> tasks = new ArrayList<>(RSCrafting.summaries(context.node.network));
        tasks.sort(
            Comparator.comparingLong(
                (TaskStatus t) -> t.info()
                    .startTime())
                .thenComparing(
                    t -> t.info()
                        .id()
                        .id()));
        Set<TaskId> latest = RSCrafting.activeTaskIds(context.node.network);
        if (!latest.equals(jobs)) {
            jobs = latest;
            ++generation;
        }
        view.setLong("generation", generation);
        visibleIds.clear();
        view.setBoolean("cancel", context.allows(Permission.CANCEL));
        view.setInteger("cancellable", jobs.size());
        if (tasks.isEmpty()) {
            taskOffset = 0;
            rowOffset = 0;
            selected = null;
            return;
        }
        taskOffset = clamp(taskOffset, tasks.size() - TASKS);
        view.setInteger("taskOffset", taskOffset);
        view.setInteger("total", tasks.size());
        TaskStatus current = null;
        NBTTagList page = new NBTTagList();
        for (int i = 0; i < tasks.size(); i++) {
            TaskStatus task = tasks.get(i);
            if (task.info()
                .id()
                .equals(selected)) current = task;
            if (i < taskOffset || i >= taskOffset + TASKS) continue;
            TaskId id = task.info()
                .id();
            visibleIds.put(id.toString(), id);
            page.appendTag(summary(task));
        }
        view.setTag("tasks", page);
        if (current == null) {
            current = tasks.get(taskOffset);
            selected = current.info()
                .id();
            rowOffset = 0;
        }
        view.setTag("selected", summary(current));
        TaskStatus detailed = RSCrafting.status(context.node.network, selected);
        if (detailed == null) return;
        List<TaskStatus.Item> items = detailed.items();
        int rows = (items.size() + COLUMNS - 1) / COLUMNS;
        rowOffset = clamp(rowOffset, rows - ROWS);
        view.setInteger("rowOffset", rowOffset);
        view.setInteger("rows", rows);
        NBTTagList details = new NBTTagList();
        for (int i = rowOffset * COLUMNS; i < Math.min(items.size(), (rowOffset + ROWS) * COLUMNS); ++i) {
            TaskStatus.Item item = items.get(i);
            NBTTagCompound detail = new NBTTagCompound();
            if (item.resource() instanceof RSKey key) detail.setTag("icon", menu.preview(key));
            detail.setString(
                "type",
                item.type()
                    .name());
            detail.setLong("extracting", item.extracting());
            detail.setLong("stored", item.stored());
            detail.setLong("processing", item.processing());
            detail.setLong("scheduled", item.scheduled());
            detail.setLong("crafting", item.crafting());
            if (item.details() instanceof RSCrafting.CraftLocation location) {
                detail.setIntArray(
                    "machine",
                    new int[] { location.dimension(), location.x(), location.y(), location.z() });
            }
            details.appendTag(detail);
        }
        view.setTag("items", details);
    }

    private NBTTagCompound summary(TaskStatus task) {
        TaskStatus.TaskInfo info = task.info();
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString(
            "id",
            info.id()
                .toString());
        if (info.resource() instanceof RSKey key) tag.setTag("icon", menu.preview(key));
        tag.setLong("amount", info.amount());
        tag.setLong("start", info.startTime());
        tag.setBoolean("cancellable", jobs.contains(info.id()));
        tag.setInteger("progress", clamp((int) (task.percentageCompleted() * 1000), 1000));
        tag.setString(
            "state",
            task.state()
                .name());
        String actor = RSCrafting.actor(context.node.network, info.id());
        if (actor != null) tag.setString("actor", actor);
        return tag;
    }

    void action(String action, NBTTagCompound payload) {
        switch (action) {
            case "tasks" -> taskOffset = payload.getInteger("offset");
            case "items" -> {
                if (selected != null && selected.toString()
                    .equals(payload.getString("id"))) {
                    rowOffset = payload.getInteger("offset");
                }
            }
            case "select" -> {
                TaskId id = visibleIds.get(payload.getString("id"));
                if (id == null) return;
                selected = id;
                rowOffset = 0;
            }
            case "cancel", "all" -> cancel(payload, action.equals("all"));
            default -> {}
        }
    }

    private void cancel(NBTTagCompound payload, boolean all) {
        if (!context.allows(Permission.CANCEL)) {
            menu.notifyUser("denied");
            return;
        }
        if (selected == null || !selected.toString()
            .equals(payload.getString("id"))) {
            menu.notifyUser("changed");
            return;
        }
        if (jobs.isEmpty() || (!all && !jobs.contains(selected))) {
            menu.notifyUser("returning");
            return;
        }
        int cost = RSWireless.cancelCost(all);
        if (!context.charge(cost, true)) {
            menu.notifyUser("energy");
            return;
        }
        RSNode anchor = context.wireless ? RSWireless.accessPoint(context.node, context.player) : context.node;
        if (anchor == null || anchor.network != context.node.network) {
            menu.notifyUser("offline");
            return;
        }
        boolean success;
        if (all) {
            // Same-size replacement is possible when a request finishes while another player submits a new job.
            if (!payload.hasKey("generation", 4) || payload.getLong("generation") != generation
                || !jobs.equals(RSCrafting.activeTaskIds(context.node.network))) {
                menu.notifyUser("changed");
                return;
            }
            success = RSCrafting.cancelAll(anchor, context.player) > 0;
        } else {
            success = RSCrafting.cancel(anchor, selected, context.player);
        }
        if (success) context.charge(cost, false);
        else menu.notifyUser("changed");
    }

    private static int clamp(int value, int max) {
        return Math.max(0, Math.min(value, max));
    }
}
