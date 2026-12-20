package com.refinedmods.refinedstorage.legacy.monitor;

import static com.refinedmods.refinedstorage.legacy.monitor.MonitorContainer.CRAFTERS_VISIBLE;
import static com.refinedmods.refinedstorage.legacy.monitor.MonitorContainer.SIDEBAR;
import static com.refinedmods.refinedstorage.legacy.monitor.MonitorScreen.TEXT;
import static com.refinedmods.refinedstorage.legacy.monitor.MonitorScreen.t;
import static net.minecraft.client.gui.Gui.drawRect;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.resources.I18n;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.lwjgl.input.Keyboard;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.craft.RSPattern;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Search in translated names locally. Retain the original nine physical slot indices even in a filtered view. */
@SideOnly(Side.CLIENT)
final class CrafterPage {

    private static final String[] VIEWS = { "visible", "not_full", "all" };
    private static final String[] MODES = { "all", "inputs", "outputs", "names" };
    private static final int X = SIDEBAR + 7;
    private static final int Y = 19;
    private static final int HEIGHT = CRAFTERS_VISIBLE * 36;
    private static final int TRACK = SIDEBAR + 174;
    private static final int SEARCH_X = SIDEBAR + 95;
    private static final Comparator<Row> ORDER = Comparator.comparing(Row::name, String.CASE_INSENSITIVE_ORDER)
        .thenComparing(
            Comparator.comparingInt(Row::priority)
                .reversed())
        .thenComparingInt(Row::dimension)
        .thenComparingInt(r -> r.tag.getInteger("x"))
        .thenComparingInt(r -> r.tag.getInteger("y"))
        .thenComparingInt(r -> r.tag.getInteger("z"));

    private static boolean autoFocus;
    private static int viewType;
    private static int searchMode;
    private final MonitorScreen ui;
    private final MonitorContainer menu;
    private final List<Row> visible = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private final Map<Integer, Row> cache = new HashMap<>();
    private GuiTextField search;
    private GuiTextField name;
    private GuiTextField priority;
    private Row editing;
    private int generation = -1;
    private String query = "";
    private int offset;
    boolean dragging;

    CrafterPage(MonitorScreen ui) {
        this.ui = ui;
        this.menu = ui.menu;
    }

    void init() {
        if (search == null) {
            search = new GuiTextField(ui.font(), SEARCH_X, 7, 71, 10);
            search.setEnableBackgroundDrawing(false);
            search.setMaxStringLength(64);
            search.setTextColor(0xFFFFFF);
            search.setFocused(autoFocus);
            name = new GuiTextField(ui.font(), X + 6, Y + 20, 150, 16);
            name.setMaxStringLength(32);
            priority = new GuiTextField(ui.font(), X + 6, Y + 53, 150, 16);
            priority.setMaxStringLength(11);
        }
    }

    void tick() {
        search.updateCursorCounter();
        name.updateCursorCounter();
        priority.updateCursorCounter();
    }

    private void refresh() {
        if (generation == menu.generation) return;
        generation = menu.generation;
        rows.clear();
        cache.keySet()
            .retainAll(menu.machines.keySet());
        menu.machines.forEach((id, tag) -> {
            Row row = cache.get(id);
            if (row == null || row.tag != tag) {
                row = new Row(tag);
                cache.put(id, row);
            }
            rows.add(row);
        });
        rows.sort(ORDER);
        filter(false);
    }

    private void filter(boolean reset) {
        query = search.getText()
            .trim()
            .toLowerCase(Locale.ROOT);
        visible.clear();
        for (Row row : rows) {
            if (viewType == 0 && row.tag.getBoolean("hidden")) continue;
            if (viewType == 1 && row.full) continue;
            if (row.match(query)) visible.add(row);
        }
        offset = reset ? 0 : Math.min(offset, maxOffset());
    }

    private int maxOffset() {
        return Math.max(0, visible.size() - CRAFTERS_VISIBLE);
    }

    void draw() {
        refresh();
        String title = I18n.format("tile.refinedstorage.autocrafter_manager.name");
        ui.font()
            .drawString(ui.fit(title, 70), X + 1, 6, TEXT);
        ui.sprite(SIDEBAR + 79, 5, 192, 32, 12, 12);
        search.drawTextBox();
        if (ui.hit(X, 4, 70, 13)) ui.tip.add(title);
        else if (ui.hit(SIDEBAR + 79, 5, 90, 12)) ui.tip.add(t("search_hint"));
        ui.redstone(0, 4);
        ui.side(0, 24, 1, viewType);
        ui.side(0, 44, 2, searchMode);
        ui.side(0, 64, 3, autoFocus ? 1 : 0);
        if (ui.hit(0, 24, 18, 18)) ui.tip.add(t("view." + VIEWS[viewType]));
        if (ui.hit(0, 44, 18, 18)) ui.tip.add(t("search." + MODES[searchMode]));
        if (ui.hit(0, 64, 18, 18)) ui.tip.add(t(autoFocus ? "focus.yes" : "focus.no"));
        ui.scrollbar(TRACK, Y + 1, HEIGHT - 2, offset, maxOffset(), dragging);
        String count = t("machines", visible.size(), rows.size());
        ui.font()
            .drawString(ui.fit(count, 160), X + 1, Y + HEIGHT + 4, TEXT);
        if (editing != null) {
            drawEditor();
            return;
        }
        if (!menu.state.getBoolean("active")) {
            drawRect(X + 1, Y + 1, X + 161, Y + HEIGHT - 1, 0xFF5B5B5B);
            ui.centered(t("offline"), X + 81, Y + HEIGHT / 2 - 4, 0xEEEEEE);
        } else if (visible.isEmpty()) {
            ui.centered(ui.fit(t("empty"), 156), X + 81, Y + HEIGHT / 2 - 4, TEXT);
        } else {
            for (int i = 0; i < CRAFTERS_VISIBLE && offset + i < visible.size(); ++i) {
                drawRow(visible.get(offset + i), Y + i * 36);
            }
        }
    }

    private void drawRow(Row row, int y) {
        boolean hidden = row.tag.getBoolean("hidden");
        boolean busy = row.tag.getBoolean("busy");
        ui.sprite(X, y, 0, 32, 162, 18);
        if (ui.hit(X, y, 144, 18)) drawRect(X, y, X + 144, y + 18, 0x305AA8BE);
        if (busy) drawRect(X + 1, y + 1, X + 3, y + 17, 0xFF17977A);
        String p = Integer.toString(row.priority());
        int right = X + 143
            - ui.font()
                .getStringWidth(p);
        ui.font()
            .drawString(ui.fit(row.name, right - X - 21), X + 5, y + 5, hidden ? 0x838383 : TEXT);
        ui.sprite(right - 16, y + 1, 96, 164, 16, 16);
        ui.font()
            .drawString(p, right, y + 5, 0x286681);
        ui.sprite(X + 145, y + 1, hidden ? 112 : 96, 148, 16, 16);
        if (ui.hit(X, y, 162, 18)) {
            ui.tip.add(row.name);
            ui.tip.add(row.location());
            ui.tip.add(t("priority_value", row.priority()));
            if (busy) ui.tip.add(t("busy"));
            if (!row.tag.getBoolean("editable")) ui.tip.add(t("denied"));
            else if (ui.mx >= X + 144) ui.tip.add(t(hidden ? "show" : "hide"));
            else ui.tip.add(t("edit_hint"));
        }
        for (int i = 0; i < 9; i++) {
            int x = X + 18 * i;
            ui.sprite(x, y + 18, 162, 32, 18, 18);
            boolean hover = ui.hit(x, y + 18, 18, 18);
            PatternPreview preview = row.patterns[i];
            if (preview != null) {
                ui.icon(preview.icon(), x + 1, y + 19);
                if (!row.highlight[i]) drawRect(x + 1, y + 19, x + 17, y + 35, 0x88757575);
                if (hover) {
                    if (preview.abridged) ui.tip.add(t("abridged"));
                    else RSPattern.tooltip(preview.pattern, ui.tip);
                    ui.tip.add(t("take_hint"));
                }
            } else if (hover) {
                ui.tip.add(t("put_hint"));
            }
            if (hover) drawRect(x + 1, y + 19, x + 17, y + 35, 0x65FFFFFF);
        }
    }

    private void drawEditor() {
        drawRect(X + 1, Y + 1, X + 161, Y + HEIGHT - 1, 0xFFDBDBDB);
        ui.font()
            .drawString(t("name"), X + 6, Y + 8, TEXT);
        name.drawTextBox();
        ui.font()
            .drawString(t("priority"), X + 6, Y + 41, TEXT);
        priority.drawTextBox();
        if (value() == null) {
            ui.font()
                .drawString(ui.fit(t("number"), 148), X + 6, Y + 72, 0xAA3333);
        }
        ui.button(X + 6, Y + 84, 72, t("save"), value() != null);
        ui.button(X + 84, Y + 84, 72, t("cancel"), true);
    }

    private Integer value() {
        try {
            return Integer.valueOf(priority.getText());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private void save() {
        Integer number = value();
        if (number == null) return;
        NBTTagCompound payload = editing.target();
        payload.setString(
            "name",
            name.getText()
                .trim());
        payload.setInteger("priority", number);
        menu.send("edit", payload);
        editing = null;
    }

    private void edit(Row row) {
        editing = row;
        name.setText(row.tag.getString("name"));
        name.setFocused(true);
        priority.setText(Integer.toString(row.priority()));
        priority.setFocused(false);
    }

    boolean key(char character, int code) {
        if (editing != null) {
            if (code == Keyboard.KEY_ESCAPE) editing = null;
            else if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) save();
            else if (code == Keyboard.KEY_TAB) {
                name.setFocused(!name.isFocused());
                priority.setFocused(!name.isFocused());
            } else if (!name.textboxKeyTyped(character, code)) priority.textboxKeyTyped(character, code);
            return true;
        }
        if (code == Keyboard.KEY_F && GuiScreen.isCtrlKeyDown()) {
            search.setFocused(true);
            return true;
        }
        if (!search.isFocused()) return false;
        if (code == Keyboard.KEY_ESCAPE || code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) {
            search.setFocused(false);
        } else if (search.textboxKeyTyped(character, code)) {
            filter(true);
        }
        return true;
    }

    boolean click(int button) {
        if (editing != null) {
            name.mouseClicked(ui.mx, ui.my, button);
            priority.mouseClicked(ui.mx, ui.my, button);
            if (button == 0 && ui.hit(X + 6, Y + 84, 72, 18)) save();
            else if (button == 0 && ui.hit(X + 84, Y + 84, 72, 18)) editing = null;
            return true;
        }
        search.mouseClicked(ui.mx, ui.my, button);
        if (ui.hit(SIDEBAR + 79, 5, 90, 12)) {
            if (button == 1) {
                search.setText("");
                filter(true);
            }
            search.setFocused(true);
            return true;
        }
        if (ui.hit(0, 4, 18, 18)) {
            if (menu.state.getBoolean("configure")) menu.send("redstone");
        } else if (ui.hit(0, 24, 18, 18)) {
            viewType = next(viewType, button, VIEWS.length);
            filter(true);
        } else if (ui.hit(0, 44, 18, 18)) {
            searchMode = next(searchMode, button, MODES.length);
            filter(true);
        } else if (ui.hit(0, 64, 18, 18)) {
            autoFocus = !autoFocus;
            search.setFocused(autoFocus);
        } else if (ui.hit(TRACK, Y + 1, 12, HEIGHT - 2)) {
            dragging = true;
            drag();
        } else if (ui.hit(X, Y, 162, HEIGHT)) {
            int target = offset + (ui.my - Y) / 36;
            if (target < visible.size() && button <= 1) clickRow(visible.get(target));
        } else return false;
        return true;
    }

    private static int next(int current, int button, int size) {
        return (current + (button == 1 ? -1 : 1) + size) % size;
    }

    private void clickRow(Row row) {
        if (!row.tag.getBoolean("editable")) return;
        NBTTagCompound payload = row.target();
        if ((ui.my - Y) % 36 < 18) {
            if (ui.mx >= X + 144) menu.send("hide", payload);
            else edit(row);
        } else {
            payload.setInteger("slot", (ui.mx - X) / 18);
            payload.setBoolean("shift", GuiScreen.isShiftKeyDown());
            ItemStack carried = menu.context.player.inventory.getItemStack();
            if (carried != null) payload.setString("pattern", String.valueOf(RSPattern.id(carried)));
            menu.send("pattern", payload);
        }
    }

    boolean quick(Slot source) {
        if (editing != null || !RSPattern.encoded(source.getStack())) return false;
        for (int i = offset; i < Math.min(offset + CRAFTERS_VISIBLE, visible.size()); i++) {
            Row row = visible.get(i);
            if (!row.tag.getBoolean("editable")) continue;
            for (int index = 0; index < row.patterns.length; index++) {
                if (row.patterns[index] != null) continue;
                NBTTagCompound payload = row.target();
                payload.setInteger("from", source.slotNumber);
                payload.setInteger("slot", index);
                payload.setString("pattern", String.valueOf(RSPattern.id(source.getStack())));
                menu.send("quick", payload);
                return true;
            }
        }
        menu.notice = "no_space";
        menu.noticeTicks = 50;
        return true;
    }

    void scroll(int delta) {
        if (editing == null && ui.hit(X, Y, 180, HEIGHT)) offset = Math.max(0, Math.min(maxOffset(), offset + delta));
    }

    void drag() {
        if (dragging) offset = ui.scrollPosition(Y + 1, HEIGHT - 2, maxOffset());
    }

    private static final class Row {

        private final NBTTagCompound tag;
        private final PatternPreview[] patterns = new PatternPreview[9];
        private final boolean[] highlight = new boolean[9];
        private final String name;
        private final boolean full;

        private Row(NBTTagCompound tag) {
            this.tag = tag;
            String custom = tag.getString("name");
            if (custom.isEmpty()) custom = tag.getString("inherited");
            if (custom.isEmpty()) {
                RSKey machine = RSKey.read(tag.getCompoundTag("machine"));
                if (machine != null) custom = MonitorScreen.displayName(machine);
            }
            name = custom.isEmpty() ? I18n.format("tile.refinedstorage.autocrafter.name") + " " + location() : custom;
            boolean occupied = true;
            for (int i = 0; i < patterns.length; ++i) {
                NBTTagCompound icon = tag.getCompoundTag("p" + i);
                RSKey key = RSKey.read(icon);
                if (key == null) occupied = false;
                else patterns[i] = new PatternPreview(key.item(1), icon.getBoolean("abridged"));
            }
            full = occupied;
        }

        private String name() {
            return name;
        }

        private int priority() {
            return tag.getInteger("priority");
        }

        private int dimension() {
            return tag.getInteger("dimension");
        }

        private String location() {
            return t("location", dimension(), tag.getInteger("x"), tag.getInteger("y"), tag.getInteger("z"));
        }

        private NBTTagCompound target() {
            NBTTagCompound payload = new NBTTagCompound();
            payload.setInteger("id", tag.getInteger("id"));
            payload.setLong("revision", tag.getLong("revision"));
            return payload;
        }

        private boolean match(String query) {
            boolean all = query.isEmpty() || ((searchMode == 0 || searchMode == 3) && (name.toLowerCase(Locale.ROOT)
                .contains(query)
                || location().toLowerCase(Locale.ROOT)
                    .contains(query)));
            boolean found = all;
            for (int i = 0; i < patterns.length; ++i) {
                highlight[i] = all || (patterns[i] != null && patterns[i].match(query));
                found |= highlight[i];
            }
            return found;
        }
    }

    private static final class PatternPreview {

        private final ItemStack pattern;
        private final boolean abridged;
        private final RSKey icon;
        private String inputs;
        private String outputs;

        private PatternPreview(ItemStack pattern, boolean abridged) {
            this.pattern = pattern;
            this.abridged = abridged;
            RSKey output = RSPattern.result(pattern);
            icon = output == null ? RSKey.of(pattern) : output;
        }

        private RSKey icon() {
            return GuiScreen.isCtrlKeyDown() ? RSKey.of(pattern) : icon;
        }

        private boolean match(String query) {
            if (searchMode == 0 || searchMode == 1) {
                if (inputs == null) inputs = text(RSPattern.inputs(pattern));
                if (inputs.contains(query)) return true;
            }
            if (searchMode == 0 || searchMode == 2) {
                if (outputs == null) outputs = text(RSPattern.outputs(pattern));
                if (outputs.contains(query)) return true;
            }
            return false;
        }

        private static String text(ResourceAmount[] values) {
            StringBuilder result = new StringBuilder();
            for (ResourceAmount amount : values) {
                if (amount == null || !(amount.resource() instanceof RSKey key)) continue;
                result.append(MonitorScreen.displayName(key))
                    .append('\n')
                    .append(key.registryName())
                    .append('\n');
            }
            return result.toString()
                .toLowerCase(Locale.ROOT);
        }
    }
}
