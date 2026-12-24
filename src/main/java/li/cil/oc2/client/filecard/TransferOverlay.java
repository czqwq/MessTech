/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.filecard;

import java.nio.file.FileAlreadyExistsException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.util.StatCollector;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.filecard.TransferPacket;
import li.cil.oc2.filecard.TransferPacket.Op;
import li.cil.oc2.net.Session;

/**
 * Modal panel inside the existing terminal. Opening a separate GuiContainer would invalidate the
 * server-side session. Neither a server packet nor a key held while typing can approve a transfer.
 */
@SideOnly(Side.CLIENT)
public final class TransferOverlay extends Gui {

    private enum Page {
        ASK,
        BROWSE,
        REVIEW,
        SAVE,
        WAIT,
        UPLOADING,
        DOWNLOADING,
        RESULT
    }

    private static final int HEIGHT = 198;
    private static final int ROWS = 5;
    private static final int ROW_HEIGHT = 15;
    private static final int TEXT = 0xffecf4ff;
    private static final int MUTED = 0xffa3b8c5;
    private static final int ACCENT = 0xff8ef3d0;
    private static final int WARNING = 0xffffb682;
    private static TransferOverlay current;

    private final Minecraft mc = Minecraft.getMinecraft();
    private final FileExchange files = new FileExchange(mc.mcDataDir.toPath());
    private final FontRenderer font = mc.fontRenderer;
    private final Session session;
    private final TransferPacket request;
    private final GuiTextField filename;
    private final boolean upload;
    private Page page;
    private long touched = System.nanoTime();
    private long shownAt = touched;
    private List<FileExchange.Entry> entries = Collections.emptyList();
    private FileExchange.Entry selected;
    private int first;
    private String notice = "";
    private byte[] content;
    private int offset;
    private int left;
    private int top;
    private int width;
    private int mouseX;
    private int mouseY;
    private volatile boolean closed;
    private volatile Runnable completed;

    private TransferOverlay(Session session, TransferPacket request) {
        this.session = session;
        this.request = request;
        upload = request.op() == Op.ASK_UPLOAD;
        page = upload ? Page.ASK : Page.SAVE;
        filename = new GuiTextField(font, 0, 0, 256, 18);
        filename.setMaxStringLength(TransferPacket.MAX_NAME_CHARS);
        filename.setText(request.name());
    }

    /** Invoked on the client tick, never on a Netty thread. */
    public static void receive(TransferPacket packet) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || !(mc.thePlayer.openContainer instanceof Session session)
            || (session.mode() != 1 && session.mode() != 3 && session.mode() != 5)
            || !packet.belongsTo(session.windowId, session.transferSessionId())) return;
        if (packet.op() == Op.ASK_UPLOAD || packet.op() == Op.OFFER_DOWNLOAD) {
            if (active(session) && current.page != Page.RESULT) {
                packet.reply(Op.CANCEL, 0, "", null);
                return;
            }
            if (current != null) current.closed = true;
            current = new TransferOverlay(session, packet);
        } else if (active(session) && current.request.token() == packet.token()) {
            current.accept(packet);
        }
    }

    private void accept(TransferPacket packet) {
        touched = System.nanoTime();
        if (page == Page.RESULT) return;
        if (packet.op() == Op.CANCEL) {
            result("canceled");
        } else if (page == Page.UPLOADING && packet.op() == Op.NEXT
            && packet.value() == offset
            && offset < content.length) {
                byte[] chunk = TransferPacket.chunk(content, offset);
                request.reply(Op.DATA, offset, "", chunk);
                offset += chunk.length;
            } else if (page == Page.UPLOADING && packet.op() == Op.DONE && offset == content.length) {
                result("sent");
            } else if (page == Page.DOWNLOADING && packet.chunkAt(offset, content.length)) {
                System.arraycopy(packet.bytes(), 0, content, offset, packet.bytes().length);
                offset += packet.bytes().length;
                if (offset == content.length) save();
                else request.reply(Op.NEXT, offset, "", null);
            } else {
                request.reply(Op.CANCEL, 0, "", null);
                result("canceled");
            }
    }

    public static boolean active(Session session) {
        return current != null && current.session == session;
    }

    public static void close(Session session) {
        if (!active(session)) return;
        current.closed = true;
        if (current.page != Page.RESULT && current.connected()) current.request.reply(Op.CANCEL, 0, "", null);
        current = null;
    }

    private boolean connected() {
        return mc.thePlayer != null && mc.thePlayer.openContainer == session
            && request.belongsTo(session.windowId, session.transferSessionId());
    }

    public static boolean key(Session session, char c, int code) {
        if (!active(session)) return false;
        if (code == Keyboard.KEY_ESCAPE) close(session);
        else if (current.page == Page.SAVE && current.filename.textboxKeyTyped(c, code)) current.notice = "";
        else if (current.page == Page.BROWSE) {
            if (code == Keyboard.KEY_PRIOR) current.move(-ROWS);
            else if (code == Keyboard.KEY_NEXT) current.move(ROWS);
            else if (code == Keyboard.KEY_UP) current.select(-1);
            else if (code == Keyboard.KEY_DOWN) current.select(1);
            else if (code == Keyboard.KEY_HOME) current.move(-current.entries.size());
            else if (code == Keyboard.KEY_END) current.move(current.entries.size());
        }
        return true;
    }

    public static boolean wheel(Session session, int delta) {
        if (!active(session)) return false;
        if (current.page == Page.BROWSE) current.move(-Integer.signum(delta));
        return true;
    }

    public static boolean click(Session session, int x, int y, int button) {
        if (!active(session)) return false;
        if (button == 0 && Display.isActive()
            && current.width > 0
            && System.nanoTime() - current.shownAt > TimeUnit.MILLISECONDS.toNanos(250)) {
            current.handleClick(x, y);
        }
        return true;
    }

    private void handleClick(int x, int y) {
        mouseX = x - left;
        mouseY = y - top;
        if (inside(10, 170, 82, 19)) {
            if (page == Page.REVIEW) page = Page.BROWSE;
            else close(session);
        } else if (inside(width - 135, 170, 125, 19)) {
            if (page == Page.ASK) browse();
            else if (page == Page.BROWSE && selected != null) {
                page = Page.REVIEW;
                // A double-click on Review must never confirm the next step too.
                shownAt = System.nanoTime();
            } else if (page == Page.REVIEW) upload(selected);
            else if (page == Page.SAVE && TransferPacket.validName(filename.getText())) {
                if (content != null) save();
                else {
                    content = new byte[request.value()];
                    page = Page.DOWNLOADING;
                    request.reply(Op.NEXT, 0, "", null);
                }
            }
        } else if (page == Page.BROWSE) {
            if (inside(10, 144, 24, 16)) move(-ROWS);
            else if (inside(38, 144, 24, 16)) move(ROWS);
            else if (inside(width - 83, 144, 73, 16)) browse();
            else if (inside(10, 47, width - 20, ROWS * ROW_HEIGHT)) {
                int row = first + (mouseY - 47) / ROW_HEIGHT;
                if (row < entries.size()) {
                    selected = entries.get(row);
                    notice = "";
                }
            }
        } else if (page == Page.SAVE) {
            filename.mouseClicked(x, y, 0);
        }
    }

    private void move(int delta) {
        first = Math.max(0, Math.min(first + delta, entries.size() - ROWS));
        if (selected != null) {
            int row = entries.indexOf(selected);
            if (row < first || row >= first + ROWS) selected = null;
        }
    }

    private void select(int delta) {
        if (entries.isEmpty()) return;
        int row = selected == null ? first : entries.indexOf(selected) + delta;
        row = Math.max(0, Math.min(row, entries.size() - 1));
        first = Math.max(row - ROWS + 1, Math.min(row, first));
        selected = entries.get(row);
        notice = "";
    }

    private void browse() {
        selected = null;
        first = 0;
        notice = "";
        io(files::list, values -> {
            entries = values;
            page = Page.BROWSE;
        }, error -> {
            page = Page.ASK;
            notice = "read_failed";
        });
    }

    private void upload(FileExchange.Entry entry) {
        io(() -> files.read(entry), bytes -> {
            page = Page.UPLOADING;
            content = bytes;
            request.reply(Op.START_UPLOAD, bytes.length, entry.name, null);
        }, error -> {
            page = Page.BROWSE;
            selected = null;
            notice = "read_failed";
        });
    }

    private void save() {
        String localName = filename.getText();
        byte[] localBytes = content;
        io(() -> {
            files.save(localName, localBytes, () -> closed);
            return localName;
        }, ignored -> result("saved"), error -> {
            page = Page.SAVE;
            notice = error instanceof FileAlreadyExistsException ? "exists" : "write_failed";
            filename.setFocused(true);
        });
    }

    /** Only the active overlay consumes the local result. Never enqueue file data on the shared network queue. */
    private <T> void io(Callable<T> task, Consumer<T> success, Consumer<Exception> failure) {
        page = Page.WAIT;
        CompletableFuture.runAsync(() -> {
            try {
                T value = task.call();
                completed = () -> success.accept(value);
            } catch (Exception error) {
                completed = () -> failure.accept(error);
            }
        });
    }

    private void result(String key) {
        closed = true;
        completed = null;
        content = null;
        page = Page.RESULT;
        touched = System.nanoTime();
        notice = key;
    }

    public static void draw(Session session, int mouseX, int mouseY, int width, int height) {
        if (!active(session)) return;
        long age = System.nanoTime() - current.touched;
        if (!current.connected() || (current.page == Page.RESULT && age > TimeUnit.SECONDS.toNanos(2))) {
            current.closed = true;
            current = null;
            return;
        }
        if (age > TransferPacket.TIMEOUT) {
            current.request.reply(Op.CANCEL, 0, "", null);
            current.result("canceled");
        } else if (current.page == Page.WAIT && current.completed != null) {
            Runnable action = current.completed;
            current.completed = null;
            action.run();
        }
        current.render(mouseX, mouseY, width, height);
    }

    private void render(int x, int y, int screenWidth, int screenHeight) {
        width = Math.min(348, screenWidth - 16);
        left = (screenWidth - width) / 2;
        top = (screenHeight - HEIGHT) / 2;
        mouseX = x - left;
        mouseY = y - top;
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        try {
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glColor4f(1, 1, 1, 1);
            drawRect(0, 0, screenWidth, screenHeight, 0xc0000000);
            box(-1, -1, width + 2, HEIGHT + 2, 0xff587682);
            box(0, 0, width, HEIGHT, 0xff121e26);
            box(0, 0, width, 24, 0xff1e3844);
            label(text(upload ? "upload" : "download"), 10, 8, ACCENT);
            String back = page == Page.RESULT ? "close" : page == Page.REVIEW ? "back" : "cancel";
            button(10, 170, 82, 19, text(back), true);
            switch (page) {
                case ASK -> {
                    paragraph("privacy", 36, TEXT);
                    label(text("source"), 10, 82, ACCENT);
                    paragraph("limit", 101, MUTED);
                    if (!notice.isEmpty()) paragraph(notice, 137, WARNING);
                    action("browse", true);
                }
                case BROWSE -> drawPicker();
                case REVIEW -> {
                    paragraph("privacy", 34, WARNING);
                    label(text("source"), 10, 78, ACCENT);
                    font.drawSplitString(selected.name, left + 10, top + 95, width - 20, TEXT);
                    label(selected.size + " B", 10, 144, MUTED);
                    action("send", true);
                }
                case SAVE -> drawSave();
                case WAIT -> label(text("wait"), 10, 85, MUTED);
                case UPLOADING, DOWNLOADING -> {
                    label(text("progress", offset, content.length), 10, 74, TEXT);
                    box(10, 95, width - 20, 6, 0xff091014);
                    box(10, 95, (width - 20) * offset / Math.max(1, content.length), 6, ACCENT);
                }
                case RESULT -> paragraph(notice, 79, "canceled".equals(notice) ? WARNING : ACCENT);
            }
        } finally {
            GL11.glPopAttrib();
        }
    }

    private void drawPicker() {
        label(text("source"), 10, 32, ACCENT);
        box(10, 47, width - 20, ROWS * ROW_HEIGHT, 0xff091014);
        if (entries.isEmpty()) paragraph("empty", 65, MUTED);
        for (int i = first; i < Math.min(first + ROWS, entries.size()); i++) {
            FileExchange.Entry entry = entries.get(i);
            int y = 47 + (i - first) * ROW_HEIGHT;
            if (selected == entry) box(10, y, width - 20, ROW_HEIGHT, 0xff235c54);
            else if (inside(10, y, width - 20, ROW_HEIGHT)) box(10, y, width - 20, ROW_HEIGHT, 0xff253743);
            String size = entry.size + " B";
            int right = width - 15 - font.getStringWidth(size);
            label(fit(entry.name, right - 22), 14, y + 3, TEXT);
            label(size, right, y + 3, MUTED);
        }
        if (!notice.isEmpty()) label(text(notice), 10, 128, WARNING);
        else if (selected != null) label(fit(selected.name, width - 20), 10, 128, ACCENT);
        else if (entries.size() == FileExchange.LIST_LIMIT)
            label(text("first", FileExchange.LIST_LIMIT), 10, 128, MUTED);
        button(10, 144, 24, 16, "<", first > 0);
        button(38, 144, 24, 16, ">", first + ROWS < entries.size());
        if (!entries.isEmpty()) {
            label((first + 1) + "-" + Math.min(first + ROWS, entries.size()) + " / " + entries.size(), 70, 148, MUTED);
        }
        button(width - 83, 144, 73, 16, text("refresh"), true);
        action("review", selected != null);
    }

    private void drawSave() {
        paragraph("trust", 33, TEXT);
        label(text("target", request.value()), 10, 73, ACCENT);
        filename.xPosition = left + 10;
        filename.yPosition = top + 92;
        filename.width = width - 20;
        filename.updateCursorCounter();
        filename.drawTextBox();
        boolean valid = TransferPacket.validName(filename.getText());
        if (!valid) paragraph("invalid_name", 122, WARNING);
        else if (!notice.isEmpty()) paragraph(notice, 122, WARNING);
        else if (font.getStringWidth(filename.getText()) > width - 28) {
            // The text box scrolls as the name is edited. Keep the extension visible for confirmation.
            label(fit(filename.getText(), width - 20), 10, 118, ACCENT);
            paragraph("keep", 132, MUTED);
        } else paragraph("keep", 122, MUTED);
        action("save", valid);
    }

    private String fit(String name, int space) {
        if (font.getStringWidth(name) <= space) return name;
        int side = (space - font.getStringWidth("...")) / 2;
        return font.trimStringToWidth(name, side) + "..." + font.trimStringToWidth(name, side, true);
    }

    private boolean inside(int x, int y, int w, int h) {
        return mouseX >= x && mouseY >= y && mouseX < x + w && mouseY < y + h;
    }

    private void action(String key, boolean enabled) {
        button(width - 135, 170, 125, 19, text(key), enabled);
    }

    private void button(int x, int y, int w, int h, String value, boolean enabled) {
        boolean hovered = enabled && inside(x, y, w, h);
        box(x, y, w, h, hovered ? 0xff366761 : enabled ? 0xff274754 : 0xff1d2b34);
        label(value, x + (w - font.getStringWidth(value)) / 2, y + (h - font.FONT_HEIGHT) / 2, enabled ? TEXT : MUTED);
    }

    private void box(int x, int y, int w, int h, int color) {
        drawRect(left + x, top + y, left + x + w, top + y + h, color);
    }

    private void label(String value, int x, int y, int color) {
        font.drawString(value, left + x, top + y, color);
    }

    private void paragraph(String key, int y, int color) {
        font.drawSplitString(text(key), left + 10, top + y, width - 20, color);
    }

    private static String text(String key, Object... args) {
        return StatCollector.translateToLocalFormatted("gui.oc2.transfer." + key, args);
    }
}
