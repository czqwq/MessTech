package li.cil.oc2.client.manual;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Client-side handbook. Pages, links and search all stay inside the resource pack. */
@SideOnly(Side.CLIENT)
public final class GuiManual extends GuiScreen {

    private static final String HOME = "manual";
    private static final int PAPER = 0xff131c22;
    private static final int PANEL = 0xff1d2b32;
    private static final int HOVER = 0xff30454e;
    private static final int TEXT = 0xffdfebef;
    private static final int DIM = 0xff99b4be;
    private static final int AMBER = 0xffffbf63;
    private static final int AQUA = 0xff75e4ca;

    private record Page(String key, String title, String terms, List<String> body) {}

    private record Position(Page page, String query, int first, int offset) {}

    private record Line(String text, int color, Page link, String code, boolean match) {}

    private final Map<String, Page> pages = new LinkedHashMap<>();
    private final Map<String, Page> entries = new LinkedHashMap<>();
    private final List<Page> results = new ArrayList<>();
    private final List<Line> lines = new ArrayList<>();
    private final Deque<Position> back = new ArrayDeque<>();
    private final Deque<Position> forward = new ArrayDeque<>();
    private final String initialEntry;
    private GuiTextField search;
    private Page page;
    private int left, right, top, bottom, split, start, pitch, rows;
    private int first, selected, offset;
    private int copied;
    private int dragging;
    private int grabOffset;

    public GuiManual() {
        this(HOME);
    }

    /** Accepts a page key, an OC2 registry path, or a full oc2:path. */
    public GuiManual(String entry) {
        initialEntry = entry == null ? HOME : entry.startsWith("oc2:") ? entry.substring(4) : entry;
    }

    private static String tr(String key, Object... args) {
        return I18n.format("gui.oc2.manual." + key, args);
    }

    private static String normalized(String text) {
        return text.toLowerCase(Locale.ROOT)
            .replace('_', ' ');
    }

    private String query() {
        String text = normalized(
            search.getText()
                .trim());
        return text.startsWith("oc2:") ? text.substring(4) : text;
    }

    /**
     * A header is "# key|title|space separated aliases". Body lines are paragraphs, "## " subheadings,
     * "> " local page references or four-space indented, individually copyable commands.
     */
    private boolean readBook(String language) {
        entries.clear();
        pages.clear();
        ResourceLocation resource = new ResourceLocation("oc2", "manual/" + language + ".txt");
        try (BufferedReader in = new BufferedReader(
            new InputStreamReader(
                mc.getResourceManager()
                    .getResource(resource)
                    .getInputStream(),
                StandardCharsets.UTF_8))) {
            Page current = null;
            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith("# ")) {
                    String[] header = line.substring(2)
                        .split("\\|", 3);
                    if (header.length < 2 || header[0].isEmpty() || header[1].isEmpty()) {
                        current = null;
                        continue;
                    }
                    String aliases = header.length == 3 ? header[2] : "";
                    current = new Page(header[0], header[1], normalized(line), new ArrayList<>());
                    pages.put(current.key, current);
                    for (String alias : aliases.split(" ")) {
                        if (!alias.isEmpty()) entries.put(alias, current);
                    }
                } else if (current != null) {
                    current.body.add(line);
                }
            }
        } catch (IOException ignored) {
            return false;
        }
        entries.putAll(pages);
        return pages.containsKey(HOME);
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        if (page == null) {
            boolean loaded = "zh_cn".equals(tr("locale")) && readBook("zh_cn");
            if (!loaded && !readBook("en_us")) {
                pages.clear();
                entries.clear();
                pages.put(HOME, new Page(HOME, tr("title"), "", List.of(tr("missing"))));
            }
            page = entries.getOrDefault(initialEntry, pages.get(HOME));
        }
        left = Math.max(6, (width - 540) / 2);
        right = width - left;
        top = Math.max(6, (height - 360) / 2);
        bottom = height - top;
        split = left + Math.min(148, (right - left) / 3);
        start = top + 44;
        pitch = fontRendererObj.FONT_HEIGHT + 3;
        rows = Math.max(1, (bottom - start - 17) / pitch);
        dragging = 0;
        String query = search == null ? "" : search.getText();
        boolean focus = search != null && search.isFocused();
        search = new GuiTextField(fontRendererObj, left + 7, top + 25, Math.max(10, split - left - 25), 13);
        search.setMaxStringLength(64);
        search.setTextColor(TEXT);
        search.setText(query);
        search.setFocused(focus);
        filter(true);
        layout(offset);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void updateScreen() {
        search.updateCursorCounter();
        if (copied > 0) copied--;
    }

    private void filter(boolean followPage) {
        String query = query();
        results.clear();
        List<Page> inBody = new ArrayList<>();
        for (Page candidate : pages.values()) {
            if (candidate.terms.contains(query)) {
                results.add(candidate);
            } else {
                for (String paragraph : candidate.body) {
                    if (!paragraph.startsWith("> ") && normalized(paragraph).contains(query)) {
                        inBody.add(candidate);
                        break;
                    }
                }
            }
        }
        results.addAll(inBody);
        first = 0;
        select(followPage ? results.indexOf(page) : 0);
    }

    private void select(int index) {
        selected = Math.max(0, Math.min(index, results.size() - 1));
        first = Math.max(selected - rows + 1, Math.min(first, selected));
    }

    private void layout(int scroll) {
        lines.clear();
        int width = Math.max(16, right - split - 24);
        String query = query();
        int firstMatch = -1;
        for (String raw : page.body) {
            String text = raw;
            Page link = null;
            String code = null;
            int color = TEXT;
            if (raw.startsWith("> ")) {
                link = entries.get(raw.substring(2));
                if (link == null) continue;
                text = "> " + link.title;
                color = AQUA;
            } else if (raw.startsWith("## ")) {
                text = raw.substring(3);
                color = AMBER;
            } else if (raw.startsWith("    ")) {
                text = code = raw.substring(4);
                color = AQUA;
            }
            boolean match = link == null && !query.isEmpty() && normalized(text).contains(query);
            if (match && firstMatch < 0) firstMatch = lines.size();
            wrap(text, width, color, link, code, match);
        }
        if (!lines.isEmpty() && lines.get(lines.size() - 1).text.isEmpty()) lines.remove(lines.size() - 1);
        if (lines.isEmpty()) lines.add(new Line(tr("missing"), DIM, null, null, false));
        if (scroll < 0 && !page.terms.contains(query)) scroll = firstMatch - 1;
        offset = clampScroll(scroll, lines.size());
    }

    /** Vanilla wraps mixed CJK / Latin text at the last space, even if it is near the start of the row. */
    private void wrap(String text, int width, int color, Page link, String code, boolean match) {
        int start = 0;
        do {
            int end = start;
            int pixels = 0;
            int boundary = start;
            while (end < text.length()) {
                char ch = text.charAt(end);
                pixels += Math.max(0, fontRendererObj.getCharWidth(ch));
                if (pixels > width && end > start) {
                    if (boundary > start) end = boundary;
                    break;
                }
                end++;
                if (end < text.length() && (ch == ' ' || ch >= 0x3000 || text.charAt(end) >= 0x3000)
                    && "。，、！？：；）】".indexOf(text.charAt(end)) < 0) boundary = end;
            }
            lines.add(new Line(text.substring(start, end), color, link, code, match));
            start = end;
            while (start < text.length() && text.charAt(start) == ' ') start++;
        } while (start < text.length());
    }

    private Position position() {
        return new Position(page, search.getText(), first, offset);
    }

    private void open(Page next, boolean resetSearch) {
        if (page != next || resetSearch && !search.getText()
            .isEmpty()) {
            if (back.size() == 64) back.removeLast();
            back.push(position());
            forward.clear();
        }
        page = next;
        if (resetSearch) search.setText("");
        search.setFocused(false);
        if (resetSearch) filter(true);
        else select(results.indexOf(page));
        layout(-1);
    }

    private void navigate(Deque<Position> from, Deque<Position> to) {
        if (from.isEmpty()) return;
        to.push(position());
        Position previous = from.pop();
        page = previous.page;
        search.setText(previous.query);
        search.setFocused(false);
        filter(true);
        first = clampScroll(previous.first, results.size());
        layout(previous.offset);
    }

    private int clampScroll(int value, int size) {
        return Math.max(0, Math.min(value, size - rows));
    }

    private void scroll(boolean index, int delta) {
        if (index) first = clampScroll(first + delta, results.size());
        else offset = clampScroll(offset + delta, lines.size());
    }

    private int rowAt(int y) {
        return y < start || y >= start + rows * pitch ? -1 : (y - start) / pitch;
    }

    private int thumbSize(int size) {
        return Math.max(9, rows * pitch * rows / size);
    }

    private int thumbTop(int size, int scroll) {
        return start + (rows * pitch - thumbSize(size)) * scroll / (size - rows);
    }

    private void bar(int x, int size, int scroll) {
        if (size <= rows) return;
        int y = thumbTop(size, scroll);
        drawRect(x - 6, start, x - 3, start + pitch * rows, 0xff0a1216);
        drawRect(x - 6, y, x - 3, y + thumbSize(size), DIM);
    }

    private void drag(int y) {
        int size = dragging == 1 ? results.size() : lines.size();
        if (size <= rows) return;
        int scroll = Math.round((float) (y - grabOffset - start) * (size - rows) / (rows * pitch - thumbSize(size)));
        if (dragging == 1) first = clampScroll(scroll, size);
        else offset = clampScroll(scroll, size);
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long elapsed) {
        if (dragging != 0 && button == 0) drag(y);
    }

    @Override
    protected void mouseMovedOrUp(int x, int y, int button) {
        dragging = 0;
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            int x = Mouse.getEventX() * width / mc.displayWidth;
            scroll(x < split, wheel > 0 ? -3 : 3);
        }
    }

    private boolean hit(int x, int y, int x0, int y0, int x1, int y1) {
        return x >= x0 && x < x1 && y >= y0 && y < y1;
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (button == 1 || button == 3) navigate(back, forward);
        if (button == 4) navigate(forward, back);
        if (button != 0) return;
        search.mouseClicked(x, y, button);
        if (search.isFocused()) return;
        if (hit(x, y, right - 102, top + 3, right - 4, top + 18)) {
            if (x < right - 82) navigate(back, forward);
            else if (x < right - 62) navigate(forward, back);
            else if (x < right - 22) open(pages.get(HOME), true);
            else mc.displayGuiScreen(null);
            return;
        }
        if (hit(x, y, split - 16, top + 25, split - 2, top + 38)) {
            search.setText("");
            filter(true);
            layout(offset);
            return;
        }
        int row = rowAt(y);
        if (row < 0 || x < left || x >= right) return;
        boolean index = x < split;
        if (x >= (index ? split : right) - 8) {
            int size = index ? results.size() : lines.size();
            if (size <= rows) return;
            int grab = y - thumbTop(size, index ? first : offset);
            grabOffset = grab >= 0 && grab < thumbSize(size) ? grab : thumbSize(size) / 2;
            dragging = index ? 1 : 2;
            drag(y);
        } else if (index) {
            if (first + row < results.size()) open(results.get(first + row), false);
        } else if (offset + row < lines.size()) {
            Line line = lines.get(offset + row);
            if (line.link != null) open(line.link, true);
            if (line.code != null) {
                setClipboardString(line.code);
                copied = 35;
            }
        }
    }

    @Override
    protected void keyTyped(char c, int key) {
        if ((isCtrlKeyDown() && key == Keyboard.KEY_F) || (!search.isFocused() && key == Keyboard.KEY_SLASH)) {
            search.setFocused(true);
            search.setCursorPositionEnd();
            search.setSelectionPos(0);
        } else if (key == Keyboard.KEY_ESCAPE && (search.isFocused() || !search.getText()
            .isEmpty())) {
                search.setFocused(false);
                search.setText("");
                filter(true);
                layout(offset);
            } else if (search.isFocused()) {
                if (key == Keyboard.KEY_UP) select(selected - 1);
                else if (key == Keyboard.KEY_DOWN) select(selected + 1);
                else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
                    if (!results.isEmpty()) open(results.get(selected), false);
                } else {
                    String before = search.getText();
                    search.textboxKeyTyped(c, key);
                    if (!before.equals(search.getText())) {
                        filter(
                            search.getText()
                                .isEmpty());
                        layout(offset);
                    }
                }
            } else if (key == Keyboard.KEY_BACK || key == Keyboard.KEY_LEFT) navigate(back, forward);
        else if (key == Keyboard.KEY_RIGHT) navigate(forward, back);
        else if (key == Keyboard.KEY_UP) scroll(false, -1);
        else if (key == Keyboard.KEY_DOWN) scroll(false, 1);
        else if (key == Keyboard.KEY_PRIOR) scroll(false, 1 - rows);
        else if (key == Keyboard.KEY_NEXT) scroll(false, rows - 1);
        else if (key == Keyboard.KEY_HOME) offset = 0;
        else if (key == Keyboard.KEY_END) offset = clampScroll(lines.size(), lines.size());
        else if (key == mc.gameSettings.keyBindInventory.getKeyCode()) mc.displayGuiScreen(null);
        else super.keyTyped(c, key);
    }

    private void label(String text, int x, int y, int width, int color) {
        if (width <= 0) return;
        if (fontRendererObj.getStringWidth(text) > width) {
            text = fontRendererObj.trimStringToWidth(text, Math.max(0, width - fontRendererObj.getStringWidth("...")))
                + "...";
        }
        fontRendererObj.drawString(text, x, y, color);
    }

    private void button(String text, int x, int w, boolean enabled, int mouseX, int mouseY) {
        boolean hot = enabled && hit(mouseX, mouseY, x, top + 3, x + w, top + 18);
        drawRect(x, top + 3, x + w - 1, top + 18, hot ? HOVER : PAPER);
        int margin = Math.max(2, (w - fontRendererObj.getStringWidth(text)) / 2);
        label(text, x + margin, top + 7, w - margin - 1, enabled ? hot ? AMBER : TEXT : 0xff5d7179);
    }

    @Override
    public void drawScreen(int x, int y, float ticks) {
        drawDefaultBackground();
        drawRect(left - 2, top - 2, right + 2, bottom + 2, 0xff080d0f);
        drawRect(left - 1, top - 1, right + 1, bottom + 1, 0xff53636a);
        drawRect(left, top, right, bottom, PANEL);
        drawRect(split, top + 21, right, bottom - 16, PAPER);
        drawRect(left, top + 20, right, top + 21, 0xff46616b);
        drawRect(left + 6, top + 5, left + 9, top + 16, AMBER);
        label(tr("title"), left + 14, top + 7, right - left - 118, TEXT);
        button("<", right - 102, 20, !back.isEmpty(), x, y);
        button(">", right - 82, 20, !forward.isEmpty(), x, y);
        button(tr("home"), right - 62, 40, true, x, y);
        button("x", right - 22, 18, true, x, y);
        search.drawTextBox();
        if (search.getText()
            .isEmpty()) {
            if (!search.isFocused()) label(tr("search"), left + 11, top + 28, search.width - 6, DIM);
        } else {
            label("x", split - 12, top + 28, 10, hit(x, y, split - 16, top + 25, split - 2, top + 38) ? AMBER : TEXT);
        }
        label(page.title, split + 10, top + 28, right - split - 20, AMBER);
        drawRect(split + 8, start - 4, right - 8, start - 3, 0xff30454e);
        bar(split, results.size(), first);
        bar(right, lines.size(), offset);
        String hint = tr("hint");
        int hover = rowAt(y);
        for (int i = 0; i < rows; i++) {
            int lineY = start + pitch * i;
            if (first + i < results.size()) {
                Page candidate = results.get(first + i);
                boolean underMouse = hover == i && x >= left && x < split - 8;
                boolean hot = underMouse || (search.isFocused() && first + i == selected);
                if (underMouse) hint = candidate.title;
                if (hot || candidate == page) drawRect(left + 3, lineY, split - 8, lineY + pitch, HOVER);
                if (candidate == page) drawRect(left + 3, lineY, left + 5, lineY + pitch, AMBER);
                label(
                    candidate.title,
                    left + 8,
                    lineY + 2,
                    split - left - 18,
                    candidate == page ? AMBER : hot ? TEXT : DIM);
            }
            if (offset + i < lines.size()) {
                Line line = lines.get(offset + i);
                boolean hot = hover == i && x >= split && x < right - 8 && (line.link != null || line.code != null);
                if (hot || line.code != null) drawRect(split + 7, lineY, right - 9, lineY + pitch, hot ? HOVER : PANEL);
                if (line.match) drawRect(split + 4, lineY, split + 6, lineY + pitch, AMBER);
                if (hot) hint = tr(line.code == null ? "follow" : "copy");
                fontRendererObj.drawString(line.text, split + 10, lineY + 2, hot ? TEXT : line.color);
            }
        }
        if (results.isEmpty()) label(tr("empty"), left + 8, start + 2, split - left - 16, DIM);
        label(tr("topics", results.size()), left + 8, bottom - 12, split - left - 12, DIM);
        String position = (offset + 1) + "-" + Math.min(offset + rows, lines.size()) + "/" + lines.size();
        int edge = right - 8 - fontRendererObj.getStringWidth(position);
        label(copied > 0 ? tr("copied") : hint, split + 10, bottom - 12, edge - split - 16, copied > 0 ? AQUA : DIM);
        fontRendererObj.drawString(position, edge, bottom - 12, DIM);
    }
}
