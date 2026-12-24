package com.refinedmods.refinedstorage.legacy.monitor;

import static com.refinedmods.refinedstorage.legacy.monitor.MonitorScreen.TEXT;
import static com.refinedmods.refinedstorage.legacy.monitor.MonitorScreen.t;
import static com.refinedmods.refinedstorage.legacy.monitor.MonitorTasks.COLUMNS;
import static com.refinedmods.refinedstorage.legacy.monitor.MonitorTasks.ROWS;
import static com.refinedmods.refinedstorage.legacy.monitor.MonitorTasks.TASKS;
import static net.minecraft.client.gui.Gui.drawRect;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.resources.I18n;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.refinedmods.refinedstorage.legacy.RSKey;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Task selector, progress and the original six-by-three resource status panel. */
@SideOnly(Side.CLIENT)
final class TaskPage {

    private static final String[] COUNTERS = { "extracting", "stored", "processing", "scheduled", "crafting" };
    private static final String[] UNITS = { "", "k", "M", "G", "T", "P", "E" };
    private final MonitorScreen ui;
    private final MonitorContainer menu;
    private NBTTagCompound view;
    private final List<Cell> tasks = new ArrayList<>();
    private final List<Cell> items = new ArrayList<>();
    private Cell selected;
    private int confirmTicks;
    private int drag;
    private int taskOffset;
    private int rowOffset;
    private int maxTasks;
    private int maxRows;
    private boolean sendTasks;
    private boolean sendRows;
    int panel;

    TaskPage(MonitorScreen ui) {
        this.ui = ui;
        this.menu = ui.menu;
    }

    private void refresh() {
        if (view == menu.state) return;
        NBTTagCompound next = menu.state;
        NBTTagCompound current = next.getCompoundTag("selected");
        boolean switched = selected == null || !selected.id()
            .equals(current.getString("id"));
        if (switched || view == null || view.getLong("generation") != next.getLong("generation")) {
            confirmTicks = 0;
        }
        if (switched) {
            if (drag == 2) drag = 0;
            sendRows = false;
        }
        view = next;
        selected = current.hasNoTags() ? null : new Cell(current);
        fill(tasks, view.getTagList("tasks", 10));
        fill(items, view.getTagList("items", 10));
        maxTasks = Math.max(0, view.getInteger("total") - TASKS);
        maxRows = Math.max(0, view.getInteger("rows") - ROWS);
        taskOffset = drag == 1 || sendTasks ? Math.min(taskOffset, maxTasks) : view.getInteger("taskOffset");
        rowOffset = drag == 2 || sendRows ? Math.min(rowOffset, maxRows) : view.getInteger("rowOffset");
    }

    private static void fill(List<Cell> cells, NBTTagList list) {
        cells.clear();
        for (int i = 0; i < list.tagCount(); ++i) cells.add(new Cell(list.getCompoundTagAt(i)));
    }

    void tick() {
        if (confirmTicks > 0) confirmTicks--;
        if (sendTasks) sendOffset("tasks", taskOffset);
        if (sendRows) sendOffset("items", rowOffset);
        sendTasks = false;
        sendRows = false;
    }

    private void sendOffset(String action, int offset) {
        NBTTagCompound payload = new NBTTagCompound();
        payload.setInteger("offset", offset);
        if (selected != null) payload.setString("id", selected.id());
        menu.send(action, payload);
    }

    void draw() {
        refresh();
        boolean active = view.getBoolean("active");
        String title = I18n.format(
            menu.context.wireless ? "item.refinedstorage.wireless_autocrafting_monitor.name"
                : "tile.refinedstorage.autocrafting_monitor.name");
        String counter = t("count", view.getInteger("total"));
        int right = panel + 246
            - ui.font()
                .getStringWidth(counter);
        ui.font()
            .drawString(ui.fit(title, right - panel - 14), panel + 8, 6, TEXT);
        ui.font()
            .drawString(counter, right, 6, TEXT);
        if (selected == null) {
            if (!active) drawRect(panel + 8, 20, panel + 229, 199, 0xFF5B5B5B);
            ui.centered(
                t(view.getBoolean("denied") ? "denied" : active ? "idle" : "offline"),
                panel + 118,
                105,
                active ? TEXT : 0xEEEEEE);
        } else {
            drawTasks();
            drawDetails();
        }
        ui.scrollbar(panel - 13, 8, 168, taskOffset, maxTasks, drag == 1);
        ui.scrollbar(panel + 235, 20, 179, rowOffset, maxRows, drag == 2);
        boolean allowed = selected != null && view.getBoolean("cancel");
        boolean single = allowed && selected.tag.getBoolean("cancellable");
        boolean all = allowed && view.getInteger("cancellable") > 0;
        ui.button(panel + 7, 205, 56, t("cancel"), single);
        ui.button(panel + 66, 205, 72, t(confirmTicks > 0 ? "confirm_all" : "cancel_all"), all);
        if (selected != null
            && ((!single && ui.hit(panel + 7, 205, 56, 18)) || (!all && ui.hit(panel + 66, 205, 72, 18))))
            ui.tip.add(t(allowed ? "returning" : "denied"));
        if (all && ui.hit(panel + 66, 205, 72, 18)) ui.tip.add(t("cancel_count", view.getInteger("cancellable")));
        if (selected != null) {
            String status = selected.percent() + " " + selected.state();
            ui.font()
                .drawString(ui.fit(status, 83), panel + 143, 210, TEXT);
            if (ui.hit(panel + 143, 205, 83, 18)) selected.taskTip(ui.tip, menu.serverOffset);
        }
        ui.redstone(panel + 229, 205);
    }

    private void drawTasks() {
        int width = panel - 23;
        for (int i = 0; i < tasks.size(); i++) {
            Cell task = tasks.get(i);
            int y = 8 + i * 24;
            boolean hover = ui.hit(8, y, width, 24);
            boolean current = selected.id()
                .equals(task.id());
            int color = current ? 0xFF375366 : (hover ? 0xFF738A9A : 0xFF596875);
            drawRect(8, y, 8 + width, y + 24, 0xFF343E45);
            drawRect(9, y + 1, 7 + width, y + 23, color);
            drawRect(9, y + 1, 7 + width, y + 2, 0x40FFFFFF);
            if (current) drawRect(8, y, 10, y + 24, 0xFF74DEFF);
            int done = (width - 2) * task.tag.getInteger("progress") / 1000;
            if (done > 0) drawRect(9, y + 21, 9 + done, y + 23, 0xFF7BEABD);
            ui.icon(task.key, 11, y + 4);
            int textWidth = width - 24;
            if (textWidth >= 25) {
                ui.font()
                    .drawString(ui.fit(task.name(), textWidth), 29, y + 3, 0xFFFFFF);
                ui.font()
                    .drawString(ui.fit(task.state(), textWidth), 29, y + 12, 0xBFF4F4);
            } else {
                ui.centered(
                    Integer.toString(task.tag.getInteger("progress") / 10),
                    29 + textWidth / 2,
                    y + 8,
                    0xBFF4F4);
            }
            if (hover) task.taskTip(ui.tip, menu.serverOffset);
        }
    }

    private void drawDetails() {
        for (int i = 0; i < items.size(); ++i) {
            int x = panel + 8 + (i % COLUMNS) * 74;
            int y = 20 + (i / COLUMNS) * 30;
            if (i % COLUMNS == 0) ui.sprite(x, y, 0, 0, 221, 30);
            Cell item = items.get(i);
            boolean hover = ui.hit(x, y, 73, 29);
            drawRect(x, y, x + 73, y + 29, item.color());
            if (hover) drawRect(x, y, x + 73, y + 29, 0x1C000000);
            ui.icon(item.key, x + 2, y + 7);
            boolean error = !item.tag.getString("type")
                .equals("NORMAL");
            if (error) ui.sprite(x + 59, y + 15, 180, 32, 12, 12);
            int line = 0;
            if (hover) ui.tip.add(item.name());
            for (String counter : COUNTERS) {
                long amount = item.tag.getLong(counter);
                if (amount <= 0) continue;
                if (hover) ui.tip.add(t(counter, item.amount(amount)));
                if (line < 2) {
                    int w = error && line == 1 ? 36 : 50;
                    String number = compact(amount);
                    int available = w - ui.font()
                        .getStringWidth(number) - 2;
                    String prefix = available >= 13 ? ui.fit(t("short." + counter), available) + " " : "";
                    ui.font()
                        .drawString(prefix + number, x + 21, y + 5 + line * 10, TEXT);
                }
                ++line;
            }
            if (line == 0) ui.font()
                .drawString(ui.fit(item.name(), 49), x + 21, y + 6, TEXT);
            if (hover && error) ui.tip.add(
                t(
                    "error." + item.tag.getString("type")
                        .toLowerCase(Locale.ROOT)));
            if (hover) {
                int[] location = item.tag.getIntArray("machine");
                if (location.length == 4) {
                    ui.tip.add(t("machine", t("location", location[0], location[1], location[2], location[3])));
                }
                if (item.abridged()) ui.tip.add(t("abridged"));
            }
        }
        if (items.isEmpty()) {
            ui.centered(ui.fit(selected.name(), 202), panel + 118, 94, TEXT);
            ui.centered(ui.fit(selected.state(), 202), panel + 118, 108, TEXT);
        }
    }

    private static String compact(long value) {
        int unit = 0;
        while (value >= 10000 && unit < UNITS.length - 1) {
            value /= 1000;
            ++unit;
        }
        return value + UNITS[unit];
    }

    boolean click(int button) {
        if (view == null) return true;
        if (button != 0) return ui.hit(0, 0, panel + 254, 231);
        if (!menu.context.wireless && ui.hit(panel + 229, 205, 18, 18) && view.getBoolean("configure")) {
            menu.send("redstone");
        } else if (maxTasks > 0 && ui.hit(panel - 13, 8, 12, 168)) {
            drag = 1;
            drag();
        } else if (maxRows > 0 && ui.hit(panel + 235, 20, 12, 179)) {
            drag = 2;
            drag();
        } else if (ui.hit(8, 8, panel - 23, tasks.size() * 24)) {
            NBTTagCompound payload = new NBTTagCompound();
            payload.setString(
                "id",
                tasks.get((ui.my - 8) / 24)
                    .id());
            confirmTicks = 0;
            menu.send("select", payload);
        } else if (selected != null && view.getBoolean("cancel")) {
            if (ui.hit(panel + 7, 205, 56, 18) && selected.tag.getBoolean("cancellable")) cancel("cancel");
            else if (ui.hit(panel + 66, 205, 72, 18) && view.getInteger("cancellable") > 0) {
                if (confirmTicks > 0) cancel("all");
                else confirmTicks = 60;
            }
        }
        return ui.hit(0, 0, panel + 254, 231);
    }

    private void cancel(String action) {
        confirmTicks = 0;
        NBTTagCompound payload = new NBTTagCompound();
        payload.setString("id", selected.id());
        payload.setLong("generation", view.getLong("generation"));
        menu.send(action, payload);
    }

    void scroll(int delta) {
        if (ui.hit(7, 7, panel - 7, 170)) setOffset(1, taskOffset + delta);
        else if (ui.hit(panel + 8, 20, 239, 179)) setOffset(2, rowOffset + delta);
    }

    void drag() {
        if (drag == 1) setOffset(1, ui.scrollPosition(8, 168, maxTasks));
        if (drag == 2) setOffset(2, ui.scrollPosition(20, 179, maxRows));
    }

    void release() {
        drag = 0;
    }

    private void setOffset(int which, int offset) {
        int target = Math.max(0, Math.min(offset, which == 1 ? maxTasks : maxRows));
        if (which == 1 && target != taskOffset) {
            taskOffset = target;
            sendTasks = true;
        } else if (which == 2 && target != rowOffset) {
            rowOffset = target;
            sendRows = true;
        }
    }

    private record Cell(NBTTagCompound tag, RSKey key) {

        private Cell(NBTTagCompound tag) {
            this(tag, RSKey.read(tag.getCompoundTag("icon")));
        }

        private String id() {
            return tag.getString("id");
        }

        private String name() {
            return key == null ? t("unknown") : MonitorScreen.displayName(key);
        }

        private boolean abridged() {
            return tag.getCompoundTag("icon")
                .getBoolean("abridged");
        }

        private String state() {
            return t(
                "state." + tag.getString("state")
                    .toLowerCase(Locale.ROOT));
        }

        private String percent() {
            int value = tag.getInteger("progress");
            return (value / 10) + (value % 10 == 0 ? "" : "." + value % 10) + "%";
        }

        private String amount(long value) {
            return key != null && key.isFluid() ? t("fluid", value) : Long.toString(value);
        }

        private int color() {
            if (tag.getLong("processing") > 0) return 0xFFD9EDF7;
            if (tag.getLong("scheduled") > 0) return 0xFFE8E5CA;
            if (tag.getLong("crafting") > 0) return 0xFFADDBC6;
            return 0xFFDBDBDB;
        }

        private void taskTip(List<String> lines, long serverOffset) {
            lines.add(t("requested", name(), amount(tag.getLong("amount"))));
            lines.add(state() + " " + percent());
            long seconds = Math.max(0, (System.currentTimeMillis() + serverOffset - tag.getLong("start")) / 1000);
            String duration = String
                .format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
            lines.add(t("elapsed", duration));
            String actor = tag.getString("actor");
            if (!actor.isEmpty()) lines.add(t("actor", actor));
            if (abridged()) lines.add(t("abridged"));
        }
    }
}
