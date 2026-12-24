/* SPDX-License-Identifier: MIT */

package li.cil.oc2.terminal;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;

import javax.annotation.Nullable;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.Constants;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unimi.dsi.fastutil.bytes.ByteArrayFIFOQueue;
import li.cil.oc2.Config;

// VT100 emulation: https://vt100.net/docs/vt100-ug/chapter3.html
public final class Terminal {

    private static final Logger LOGGER = LogManager.getLogger(Terminal.class);

    public static final int WIDTH = 80, HEIGHT = 24;
    public static final int CHAR_WIDTH = 8;
    public static final int CHAR_HEIGHT = 16;
    public static final int COLOR_WHITE = Color.WHITE;

    private static final int TAB_WIDTH = 8;
    private static final char UNRENDERABLE = '?';
    private static final int MAX_EXPECTED_LISTENERS = 4;
    private static final int MAX_INPUT_SIZE = 4 * 1024;
    private static final byte[] EMPTY_INPUT = new byte[0];
    private static final int FORMAT = 0x4F435401; // OCT, layout version 1
    // UTF-16 BMP glyph, packed color and style. Keep individual messages under 1.7.10's payload limit.
    private static final int HEADER_BYTES = 128;
    private static final int ROW_BYTES = 4 * WIDTH;
    private static final int MAX_HISTORY = 4000;
    private static final int SNAPSHOT_ROWS = 64;
    // RegionFile rejects a whole chunk at 256 sectors. Budget 64 KiB of uncompressed data per terminal,
    // including the parser, both screens if present and a full input queue. Trim only the oldest history.
    private static final int NBT_ROWS = (64 * 1024 - HEADER_BYTES - MAX_INPUT_SIZE) / ROW_BYTES;
    private static final String NBT_SCREEN = "oc2Terminal";
    private static final String NBT_INPUT = "oc2TerminalInput";
    // The legacy encoding cannot say which button came up, so every release reports the same code.
    private static final int MOUSE_RELEASE_BUTTON = 3;
    private static final byte[] PASTE_START = "\033[200~".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PASTE_END = "\033[201~".getBytes(StandardCharsets.US_ASCII);

    @SuppressWarnings("unused")
    private static final class Color {

        static final int BLACK = 0;
        static final int RED = 1;
        static final int GREEN = 2;
        static final int YELLOW = 3;
        static final int BLUE = 4;
        static final int MAGENTA = 5;
        static final int CYAN = 6;
        static final int WHITE = 7;
    }

    @SuppressWarnings("unused")
    private static final class Mode {

        static final int IRM = 4; // Insert/Replace Mode
        static final int LNM = 20; // Line Feed/New Line Mode
        static final int DECCKM = 1; // Cursor key
        static final int DECANM = 2; // ANSI/VT52
        static final int DECCOLM = 3; // Column
        static final int DECSCLM = 4; // Scrolling
        static final int DECSCNM = 5; // Screen
        static final int DECOM = 6; // Origin
        static final int DECAWM = 7; // Auto wrap
        static final int DECARM = 8; // Auto-repeating
        static final int DECINLM = 9; // Interlace
        static final int DECTCEM = 25; // Text cursor enable
        static final int ALT_BUFFER = 47;
        static final int ALT_BUFFER_CLEAR = 1047;
        static final int SAVE_CURSOR = 1048;
        static final int ALT_BUFFER_AND_CURSOR = 1049;
        static final int MOUSE_TRACKING = 1000;
        static final int MOUSE_BUTTON_MOTION = 1002;
        static final int MOUSE_ANY_MOTION = 1003;
        static final int MOUSE_SGR = 1006;
        static final int ALTERNATE_SCROLL = 1007;
        static final int BRACKETED_PASTE = 2004;
    }

    private static final int COLOR_MASK = 0b111;
    private static final int COLOR_FOREGROUND_SHIFT = 3;
    private static final int COLOR_BACKGROUND_BRIGHT_MASK = 1 << 6;
    private static final int COLOR_FOREGROUND_BRIGHT_MASK = 1 << 7;
    private static final int COLOR_BACKGROUND_MASK = COLOR_MASK | COLOR_BACKGROUND_BRIGHT_MASK;

    private static final int STYLE_BOLD_MASK = 1;
    private static final int STYLE_DIM_MASK = 1 << 1;
    private static final int STYLE_UNDERLINE_MASK = 1 << 2;
    private static final int STYLE_BLINK_MASK = 1 << 3;
    private static final int STYLE_INVERT_MASK = 1 << 4;
    private static final int STYLE_HIDDEN_MASK = 1 << 5;

    // Default style: no modifiers, white foreground, black background.
    private static final byte DEFAULT_COLORS = Color.WHITE << COLOR_FOREGROUND_SHIFT;
    private static final byte DEFAULT_STYLE = 0;
    private static final int DEFAULT_PRIVATE_MODES = 1 << Mode.DECAWM | 1 << Mode.DECTCEM;

    private static final int SGR_FOREGROUND_EXTENDED = 38;
    private static final int SGR_BACKGROUND_EXTENDED = 48;

    // DEC special graphics covers _ through ~; the font holds those glyphs at ch - ACS_FIRST.
    private static final char ACS_FIRST = 0x5F, ACS_LAST = 0x7E;

    private static final int CELL_COLORS_SHIFT = 16;
    private static final int CELL_STYLE_SHIFT = 24;

    // --------------------------------------------------------------------- //

    public interface Listener {

        void handleTerminalChanged();
    }

    public static final class SavedScreen {

        public char[] buffer;
        public byte[] colors, styles;
        @Nullable
        public SavedCursor cursor;
    }

    public static final class SavedCursor {

        public int x, y;
        public byte color = DEFAULT_COLORS, style = DEFAULT_STYLE;
        public boolean isG0Graphics, isG1Graphics, isShiftedOut, isOriginMode, isWrapPending;

        void reset() {
            x = y = 0;
            color = DEFAULT_COLORS;
            style = DEFAULT_STYLE;
            isG0Graphics = isG1Graphics = isShiftedOut = isOriginMode = isWrapPending = false;
        }

        void write(final ByteBuffer out) {
            out.put((byte) x);
            out.put((byte) y);
            out.put(color);
            out.put(style);
            out.put(
                (byte) ((isG0Graphics ? 1 : 0) | (isG1Graphics ? 2 : 0)
                    | (isShiftedOut ? 4 : 0)
                    | (isOriginMode ? 8 : 0)
                    | (isWrapPending ? 16 : 0)));
        }

        boolean read(final ByteBuffer in) {
            x = in.get() & 0xFF;
            y = in.get() & 0xFF;
            color = in.get();
            style = in.get();
            final int flags = in.get() & 0xFF;
            isG0Graphics = (flags & 1) != 0;
            isG1Graphics = (flags & 2) != 0;
            isShiftedOut = (flags & 4) != 0;
            isOriginMode = (flags & 8) != 0;
            isWrapPending = (flags & 16) != 0;
            return x < WIDTH && y < HEIGHT && flags <= 31;
        }
    }

    public static final class Scrollback {

        public char[] buffer = new char[0];
        public byte[] colors = new byte[0], styles = new byte[0];
        public long lineCount;
        public int offset;
    }

    // --------------------------------------------------------------------- //

    private final ByteArrayFIFOQueue input = new ByteArrayFIFOQueue(32);
    private final char[] buffer = new char[WIDTH * HEIGHT];
    private final byte[] colors = new byte[WIDTH * HEIGHT];
    private final byte[] styles = new byte[WIDTH * HEIGHT];
    private final boolean[] tabs = new boolean[WIDTH];
    private TerminalParser parser = new TerminalParser();
    private boolean isG0Graphics, isG1Graphics, isShiftedOut;
    private int modes, privateModes, highPrivateModes;
    private int scrollFirst, scrollLast = HEIGHT - 1;
    private int x, y;
    private boolean isWrapPending;
    private SavedCursor savedCursor = new SavedCursor();
    @Nullable
    private SavedScreen savedScreen;

    // Color info packed into one byte for compact storage
    // 0-2: background color (index)
    // 3-5: foreground color (index)
    private byte color;
    // Style info packed into one byte for compact storage
    private byte style;

    private final transient Set<Listener> listeners = Collections
        .synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private transient boolean displayOnly; // Set on client to not send responses to status requests.
    private transient boolean hasPendingBell;
    private transient boolean isDeferringChangeNotification;
    private transient boolean hasDeferredChanges;

    private final transient TerminalParser.Sink sink = new ParserSink();

    // Ring buffer of the rows that scrolled off the top of the screen, allocated on first use.
    @Nullable
    private transient char[] historyBuffer;
    @Nullable
    private transient byte[] historyColors, historyStyles;
    private transient int historyStart, historySize;
    private transient long historyLineCount;
    private transient int scrollOffset;
    private transient String scrollTag = "";
    private transient long scrollTagKey = -1;

    // --------------------------------------------------------------------- //

    public Terminal() {
        RIS();
    }

    private static int clamp(final long value, final int min, final int max) {
        return (int) Math.max(min, Math.min(max, value));
    }

    private static int historyLimit() {
        return clamp(Config.terminalScrollbackLines, 0, MAX_HISTORY);
    }

    public synchronized void put(final byte[] output) {
        putOutput(ByteBuffer.wrap(output));
    }

    public synchronized byte[] drainInput() {
        if (input.isEmpty()) {
            return EMPTY_INPUT;
        }
        final byte[] result = new byte[input.size()];
        for (int i = 0; i < result.length; ++i) {
            result[i] = input.dequeueByte();
        }
        return result;
    }

    /** A cold start also clears history. A guest RIS sequence resets only the active screen. */
    public synchronized void reset() {
        input.clear();
        hasPendingBell = false;
        historyBuffer = null;
        historyColors = historyStyles = null;
        historyStart = historySize = 0;
        historyLineCount = 0;
        RIS();
    }

    public synchronized void write(final NBTTagCompound tag) {
        tag.setByteArray(NBT_SCREEN, snapshotWithin(NBT_ROWS));
        if (input.isEmpty()) {
            tag.removeTag(NBT_INPUT);
        } else {
            final byte[] pending = drainInput();
            putInput(ByteBuffer.wrap(pending));
            tag.setByteArray(NBT_INPUT, pending);
        }
    }

    public synchronized void read(final NBTTagCompound tag) {
        displayOnly = false;
        if (!tag.hasKey(NBT_SCREEN, Constants.NBT.TAG_BYTE_ARRAY) || !decode(tag.getByteArray(NBT_SCREEN), false)) {
            reset();
            return;
        }
        if (tag.hasKey(NBT_INPUT, Constants.NBT.TAG_BYTE_ARRAY)) {
            putInput(ByteBuffer.wrap(tag.getByteArray(NBT_INPUT)));
        }
    }

    /** Fits a 1.7.10 custom payload even if the guest has switched to the alternate screen. */
    public synchronized byte[] snapshot() {
        return snapshotWithin(HEIGHT + SNAPSHOT_ROWS);
    }

    private byte[] snapshotWithin(final int totalRows) {
        return snapshot(totalRows - (isAltBufferActive() ? 2 * HEIGHT : HEIGHT));
    }

    public synchronized byte[] snapshot(final int maxRows) {
        final int rows = clamp(maxRows, 0, historySize);
        final ByteBuffer header = ByteBuffer.allocate(HEADER_BYTES);
        header.putInt(FORMAT);
        header.putInt(modes);
        header.putInt(privateModes);
        header.putInt(highPrivateModes);
        header.put((byte) scrollFirst);
        header.put((byte) scrollLast);
        final SavedCursor current = new SavedCursor();
        saveCursor(current);
        current.write(header);
        savedCursor.write(header);
        for (int i = 0; i < WIDTH; i += 8) {
            int mask = 0;
            for (int bit = 0; bit < 8; bit++) {
                if (tabs[i + bit]) {
                    mask |= 1 << bit;
                }
            }
            header.put((byte) mask);
        }
        parser.write(header);
        header.put((byte) (savedScreen == null ? 0 : savedScreen.cursor == null ? 1 : 2));
        if (savedScreen != null && savedScreen.cursor != null) {
            savedScreen.cursor.write(header);
        }
        header.putLong(historyLineCount);
        header.putShort((short) Math.min(scrollOffset, rows));
        header.putShort((short) rows);
        final int screenRows = savedScreen == null ? HEIGHT : HEIGHT * 2;
        final ByteBuffer out = ByteBuffer.allocate(header.position() + (screenRows + rows) * ROW_BYTES);
        header.flip();
        out.put(header);
        writeCharacters(out, buffer, 0, buffer.length);
        out.put(colors);
        out.put(styles);
        if (savedScreen != null) {
            writeCharacters(out, savedScreen.buffer, 0, buffer.length);
            out.put(savedScreen.colors);
            out.put(savedScreen.styles);
        }
        if (rows > 0) {
            writeRows(out, historySize - rows, rows);
        }
        return out.array();
    }

    private static void writeCharacters(final ByteBuffer out, final char[] text, final int offset, final int length) {
        out.asCharBuffer()
            .put(text, offset, length);
        out.position(out.position() + length * Character.BYTES);
    }

    private static void readCharacters(final ByteBuffer in, final char[] text, final int offset, final int length) {
        in.asCharBuffer()
            .get(text, offset, length);
        in.position(in.position() + length * Character.BYTES);
    }

    private void writeRows(final ByteBuffer out, final int first, final int rows) {
        assert historyBuffer != null && historyColors != null && historyStyles != null;
        for (int i = first; i < first + rows; i++) {
            final int from = (historyStart + i) * WIDTH % historyBuffer.length;
            writeCharacters(out, historyBuffer, from, WIDTH);
            out.put(historyColors, from, WIDTH);
            out.put(historyStyles, from, WIDTH);
        }
    }

    /** Restoring a network snapshot never enqueues a guest status reply on the client. */
    public synchronized boolean restore(final byte[] snapshot) {
        return decode(snapshot, true);
    }

    private boolean decode(final byte[] snapshot, final boolean client) {
        if (snapshot == null || snapshot.length < HEIGHT * ROW_BYTES
            || snapshot.length > HEADER_BYTES + (HEIGHT * 2 + MAX_HISTORY) * ROW_BYTES) {
            return false;
        }
        // Validate the entire header and payload size before replacing the current display.
        final ByteBuffer in = ByteBuffer.wrap(snapshot);
        try {
            if (in.getInt() != FORMAT) {
                return false;
            }
            final int newModes = in.getInt();
            final int newPrivate = in.getInt();
            final int newHighPrivate = in.getInt();
            final int first = in.get() & 0xFF;
            final int last = in.get() & 0xFF;
            final SavedCursor current = new SavedCursor();
            final SavedCursor saved = new SavedCursor();
            if (first >= last || last >= HEIGHT || !current.read(in) || !saved.read(in)) {
                return false;
            }
            final byte[] tabBits = new byte[WIDTH / 8];
            in.get(tabBits);
            final TerminalParser newParser = new TerminalParser();
            if (!newParser.read(in)) {
                return false;
            }
            final int alternate = in.get() & 0xFF;
            final SavedScreen screen = alternate == 0 ? null : new SavedScreen();
            if (alternate > 2) {
                return false;
            }
            if (alternate == 2) {
                screen.cursor = new SavedCursor();
                if (!screen.cursor.read(in)) {
                    return false;
                }
            }
            final long lines = in.getLong();
            final int offset = in.getShort();
            final int rows = in.getShort();
            final int screenRows = screen == null ? HEIGHT : HEIGHT * 2;
            if (rows < 0 || rows > MAX_HISTORY
                || offset < 0
                || offset > rows
                || lines < rows
                || in.remaining() != (screenRows + rows) * ROW_BYTES) {
                return false;
            }
            displayOnly = client;
            input.clear();
            hasPendingBell = false;
            modes = newModes;
            privateModes = newPrivate;
            highPrivateModes = newHighPrivate;
            scrollFirst = first;
            scrollLast = last;
            restoreCursor(current);
            savedCursor = saved;
            for (int i = 0; i < WIDTH; ++i) {
                tabs[i] = (tabBits[i / 8] & (1 << (i % 8))) != 0;
            }
            parser = newParser;
            readCharacters(in, buffer, 0, buffer.length);
            in.get(colors);
            in.get(styles);
            savedScreen = screen;
            if (screen != null) {
                screen.buffer = new char[buffer.length];
                screen.colors = new byte[colors.length];
                screen.styles = new byte[styles.length];
                readCharacters(in, screen.buffer, 0, buffer.length);
                in.get(screen.colors);
                in.get(screen.styles);
            }
            historyStart = 0;
            historySize = Math.min(historyLimit(), rows);
            historyLineCount = lines;
            scrollOffset = screen == null ? Math.min(offset, historySize) : 0;
            if (historySize > 0) {
                allocateHistory(initialCapacity(historySize));
                readRows(in, rows, historySize);
            } else {
                historyBuffer = null;
                historyColors = historyStyles = null;
            }
            notifyChanged();
            return true;
        } catch (final BufferUnderflowException ignored) {
            return false;
        }
    }

    private void readRows(final ByteBuffer in, final int rows, final int kept) {
        assert historyBuffer != null && historyColors != null && historyStyles != null;
        in.position(in.position() + (rows - kept) * ROW_BYTES);
        for (int i = 0; i < kept; i++) {
            final int to = (historyStart + i) * WIDTH % historyBuffer.length;
            readCharacters(in, historyBuffer, to, WIDTH);
            in.get(historyColors, to, WIDTH);
            in.get(historyStyles, to, WIDTH);
        }
    }

    /** A history request addresses lines by absolute row so display updates can continue during transit. */
    public synchronized long oldestLine() {
        return historyLineCount - historySize;
    }

    public synchronized byte[] historyBefore(final long first) {
        if (first <= oldestLine() || first > historyLineCount) {
            return EMPTY_INPUT;
        }
        final int end = (int) (first - oldestLine());
        final int rows = Math.min(SNAPSHOT_ROWS, end);
        final ByteBuffer out = ByteBuffer.allocate(Long.BYTES + rows * ROW_BYTES);
        out.putLong(first);
        writeRows(out, end - rows, rows);
        return out.array();
    }

    public synchronized boolean prependHistory(final byte[] history) {
        if (history == null || history.length <= Long.BYTES
            || history.length > Long.BYTES + SNAPSHOT_ROWS * ROW_BYTES) {
            return false;
        }
        final ByteBuffer in = ByteBuffer.wrap(history);
        final long first = in.getLong();
        final int rows = in.remaining() / ROW_BYTES;
        if (first != oldestLine() || first < rows || in.remaining() % ROW_BYTES != 0) {
            return false;
        }
        final int kept = Math.min(rows, historyLimit() - historySize);
        if (kept <= 0) {
            return false;
        }
        ensureCapacity(historySize + kept);
        assert historyBuffer != null;
        final int capacity = historyBuffer.length / WIDTH;
        historyStart = (historyStart + capacity - kept) % capacity;
        readRows(in, rows, kept);
        historySize += kept;
        notifyChanged();
        return true;
    }

    // --------------------------------------------------------------------- //

    public int getWidth() {
        return WIDTH * CHAR_WIDTH;
    }

    public int getHeight() {
        return HEIGHT * CHAR_HEIGHT;
    }

    public void setDisplayOnly(final boolean value) {
        displayOnly = value;
    }

    public void addListener(final Listener listener) {
        listeners.add(listener);

        // Runtime quasi-assert to avoid leaking listeners again...
        if (listeners.size() > MAX_EXPECTED_LISTENERS) {
            LOGGER.warn("Terminal has {} listeners; one is likely not being removed.", listeners.size());
        }
    }

    public void removeListener(final Listener listener) {
        listeners.remove(listener);
    }

    // --------------------------------------------------------------------- //

    public boolean isCursorKeyApplicationMode() {
        return getPrivateMode(Mode.DECCKM);
    }

    public boolean isNewLineMode() {
        return getMode(Mode.LNM);
    }

    public boolean isCursorVisible() {
        return getPrivateMode(Mode.DECTCEM);
    }

    public boolean isMouseReportingEnabled() {
        return getPrivateMode(Mode.MOUSE_TRACKING) || isMouseMotionReportingEnabled(true);
    }

    public boolean isMouseMotionReportingEnabled(final boolean buttonDown) {
        return getPrivateMode(Mode.MOUSE_ANY_MOTION) || buttonDown && getPrivateMode(Mode.MOUSE_BUTTON_MOTION);
    }

    public int getCursorX() {
        return x;
    }

    public int getCursorY() {
        return y;
    }

    public int getCell(final int index) {
        return packCell(buffer[index], colors[index], styles[index]);
    }

    public int getDisplayCell(final int row, final int column) {
        if (scrollOffset == 0) {
            return getCell(row * WIDTH + column);
        }

        if (row == 0) {
            final String tag = getScrollTag();
            final int tagColumn = column - (WIDTH - tag.length());
            if (tagColumn >= 0) {
                return packCell(tag.charAt(tagColumn), DEFAULT_COLORS, (byte) STYLE_INVERT_MASK);
            }
        }

        final int line = row - scrollOffset;
        if (line >= 0) {
            return getCell(line * WIDTH + column);
        }

        assert historyBuffer != null && historyColors != null && historyStyles != null;
        final int capacity = historyBuffer.length / WIDTH;
        final int index = (historyStart + historySize + line) % capacity * WIDTH + column;
        return packCell(historyBuffer[index], historyColors[index], historyStyles[index]);
    }

    private static int packCell(final char character, final byte colors, final byte styles) {
        return character | ((colors & 0xFF) << CELL_COLORS_SHIFT) | ((styles & 0xFF) << CELL_STYLE_SHIFT);
    }

    public static int getCharacter(final int cell) {
        return cell & 0xFFFF;
    }

    public static int getForegroundColorIndex(final int cell) {
        return isInverted(cell) ? backgroundColorIndexOf(cell) : foregroundColorIndexOf(cell);
    }

    public static int getBackgroundColorIndex(final int cell) {
        return isInverted(cell) ? foregroundColorIndexOf(cell) : backgroundColorIndexOf(cell);
    }

    public static boolean isBold(final int cell) {
        return (cell >> CELL_STYLE_SHIFT & STYLE_BOLD_MASK) != 0;
    }

    public static boolean isDim(final int cell) {
        return (cell >> CELL_STYLE_SHIFT & STYLE_DIM_MASK) != 0;
    }

    public static boolean isUnderline(final int cell) {
        return (cell >> CELL_STYLE_SHIFT & STYLE_UNDERLINE_MASK) != 0;
    }

    public static boolean isVisible(final int cell) {
        return (cell >> CELL_STYLE_SHIFT & STYLE_HIDDEN_MASK) == 0;
    }

    public static boolean isBlinking(final int cell) {
        return (cell >> CELL_STYLE_SHIFT & STYLE_BLINK_MASK) != 0;
    }

    public static boolean isForegroundBright(final int cell) {
        return isInverted(cell) ? backgroundBrightOf(cell) : foregroundBrightOf(cell);
    }

    public static boolean isBackgroundBright(final int cell) {
        return isInverted(cell) ? foregroundBrightOf(cell) : backgroundBrightOf(cell);
    }

    private static boolean foregroundBrightOf(final int cell) {
        return (cell >> CELL_COLORS_SHIFT & COLOR_FOREGROUND_BRIGHT_MASK) != 0;
    }

    private static boolean backgroundBrightOf(final int cell) {
        return (cell >> CELL_COLORS_SHIFT & COLOR_BACKGROUND_BRIGHT_MASK) != 0;
    }

    private static boolean isInverted(final int cell) {
        return (cell >> CELL_STYLE_SHIFT & STYLE_INVERT_MASK) != 0;
    }

    private static int foregroundColorIndexOf(final int cell) {
        return cell >> (CELL_COLORS_SHIFT + COLOR_FOREGROUND_SHIFT) & COLOR_MASK;
    }

    private static int backgroundColorIndexOf(final int cell) {
        return cell >> CELL_COLORS_SHIFT & COLOR_MASK;
    }

    // --------------------------------------------------------------------- //

    public int getScrollOffset() {
        return scrollOffset;
    }

    public int getScrollbackSize() {
        return historySize;
    }

    public synchronized long getScrollAnchor() {
        return scrollOffset == 0 ? Long.MAX_VALUE : historyLineCount - scrollOffset;
    }

    public synchronized void setScrollAnchor(final long anchor) {
        if (isAltBufferActive()) {
            return;
        }

        setScrollOffset(clamp(historyLineCount - Math.max(0, anchor), 0, historySize));
    }

    public synchronized boolean scrollBy(final int lines) {
        return !isAltBufferActive() && setScrollOffset(clamp((long) scrollOffset + lines, 0, historySize));
    }

    public synchronized Scrollback getScrollback() {
        final Scrollback scrollback = new Scrollback();
        scrollback.buffer = new char[historySize * WIDTH];
        scrollback.colors = new byte[historySize * WIDTH];
        scrollback.styles = new byte[historySize * WIDTH];
        if (historyBuffer != null && historyColors != null && historyStyles != null) {
            final int capacity = historyBuffer.length / WIDTH;
            for (int i = 0; i < historySize; i++) {
                final int from = (historyStart + i) % capacity * WIDTH;
                System.arraycopy(historyBuffer, from, scrollback.buffer, i * WIDTH, WIDTH);
                System.arraycopy(historyColors, from, scrollback.colors, i * WIDTH, WIDTH);
                System.arraycopy(historyStyles, from, scrollback.styles, i * WIDTH, WIDTH);
            }
        }
        scrollback.lineCount = historyLineCount;
        scrollback.offset = scrollOffset;
        return scrollback;
    }

    public synchronized void setScrollback(final Scrollback scrollback) {
        if (scrollback.buffer.length % WIDTH != 0 || scrollback.buffer.length != scrollback.colors.length
            || scrollback.buffer.length != scrollback.styles.length) {
            throw new IllegalArgumentException("Invalid terminal scrollback dimensions");
        }
        final int rows = scrollback.buffer.length / WIDTH;
        final int kept = Math.min(rows, historyLimit());
        if (kept > 0) {
            allocateHistory(initialCapacity(kept));
            assert historyBuffer != null && historyColors != null && historyStyles != null;
            final int from = (rows - kept) * WIDTH;
            System.arraycopy(scrollback.buffer, from, historyBuffer, 0, kept * WIDTH);
            System.arraycopy(scrollback.colors, from, historyColors, 0, kept * WIDTH);
            System.arraycopy(scrollback.styles, from, historyStyles, 0, kept * WIDTH);
        }
        historyStart = 0;
        historySize = kept;
        historyLineCount = Math.max(kept, scrollback.lineCount);
        scrollOffset = isAltBufferActive() ? 0 : clamp(scrollback.offset, 0, historySize);
        notifyChanged();
    }

    // --------------------------------------------------------------------- //

    public synchronized boolean consumePendingBell() {
        if (!hasPendingBell) {
            return false;
        }

        hasPendingBell = false;
        return true;
    }

    public synchronized int readInput() {
        if (input.isEmpty()) {
            return -1;
        } else {
            return input.dequeueByte() & 0xFF;
        }
    }

    @Nullable
    public synchronized ByteBuffer getInput() {
        if (input.isEmpty()) {
            return null;
        } else {
            final ByteBuffer buffer = ByteBuffer.allocate(input.size());
            while (!input.isEmpty()) {
                buffer.put(input.dequeueByte());
            }
            buffer.flip();
            return buffer;
        }
    }

    public synchronized void putInput(final ByteBuffer values) {
        while (values.hasRemaining() && input.size() < MAX_INPUT_SIZE) {
            input.enqueue(values.get());
        }
    }

    public synchronized void putOutput(final ByteBuffer values) {
        isDeferringChangeNotification = true;
        try {
            while (values.hasRemaining()) {
                parser.put(values.get(), sink);
            }
        } finally {
            isDeferringChangeNotification = false;
            if (hasDeferredChanges) {
                hasDeferredChanges = false;
                notifyChanged();
            }
        }
    }

    public synchronized void putPaste(final String value) {
        final boolean bracketed = isBracketedPasteMode();
        final int free = MAX_INPUT_SIZE - input.size() - (bracketed ? PASTE_START.length + PASTE_END.length : 0);
        if (free < 0) {
            return;
        }
        // Bound clipboard work and truncate only at a UTF-8 character boundary, before the closing bracket.
        int end = Math.min(value.length(), free);
        if (end > 0 && Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        final byte[] bytes = value.substring(0, end)
            .replace("\033", "")
            .getBytes(StandardCharsets.UTF_8);
        int length = Math.min(bytes.length, free);
        while (length > 0 && length < bytes.length && (bytes[length] & 0xC0) == 0x80) {
            length--;
        }
        if (bracketed) {
            putInput(ByteBuffer.wrap(PASTE_START));
        }
        putInput(ByteBuffer.wrap(bytes, 0, length));
        if (bracketed) {
            putInput(ByteBuffer.wrap(PASTE_END));
        }
    }

    public synchronized boolean putScroll(final boolean isUp, final int lines) {
        if (!getPrivateMode(Mode.ALTERNATE_SCROLL) || !isAltBufferActive()) {
            return false;
        }

        final String sequence = (isCursorKeyApplicationMode() ? "\033O" : "\033[") + (isUp ? 'A' : 'B');
        for (int i = 0; i < lines; i++) {
            putInput(sequence);
        }

        return true;
    }

    public synchronized void putMouseEvent(final int button, final int column, final int row, final boolean isPressed) {
        if (getPrivateMode(Mode.MOUSE_SGR)) {
            putInput(
                String.format(Locale.ROOT, "\033[<%d;%d;%d%c", button, column + 1, row + 1, isPressed ? 'M' : 'm'));
        } else {
            putInput("\033[M");
            putInput((byte) (' ' + (isPressed ? button : MOUSE_RELEASE_BUTTON)));
            putInput((byte) (' ' + column + 1));
            putInput((byte) (' ' + row + 1));
        }
    }

    private void putInput(final String value) {
        for (int i = 0; i < value.length(); i++) {
            putInput((byte) value.charAt(i));
        }
    }

    public synchronized void putInput(final byte value) {
        if (input.size() < MAX_INPUT_SIZE) {
            input.enqueue(value);
        }
    }

    public synchronized void putOutput(final byte value) {
        parser.put(value, sink);
    }

    // --------------------------------------------------------------------- //

    private final class ParserSink implements TerminalParser.Sink {

        @Override
        public void print(final char ch) {
            if (!Character.isLowSurrogate(ch)) {
                putChar(ch == '\uFFFD' || Character.isHighSurrogate(ch) ? UNRENDERABLE : ch);
            }
        }

        @Override
        public void execute(final byte control) {
            executeControl(control);
        }

        @Override
        public void escapeDispatch(final char intermediate, final char finalByte) {
            switch (intermediate) {
                case '(' -> isG0Graphics = isGraphicsSet(finalByte); // SCS – Select Character Set
                case ')' -> isG1Graphics = isGraphicsSet(finalByte); // SCS – Select Character Set
                case '#' -> {
                    if (finalByte == '8') { // DECALN – Screen Alignment Display
                        Arrays.fill(buffer, 'E');
                        notifyChanged();
                    }
                }
                default -> {
                    switch (finalByte) {
                        case 'D' -> IND(); // IND – Index
                        case 'E' -> NEL(); // NEL – Next Line
                        case 'M' -> RI(); // RI – Reverse Index
                        case '7' -> DECSC(); // DECSC – Save Cursor (DEC Private)
                        case '8' -> DECRC(); // DECRC – Restore Cursor (DEC Private)
                        case 'H' -> HTS(); // HTS – Horizontal Tabulation Set
                        case 'c' -> RIS(); // RIS – Reset To Initial State
                    }
                }
            }
        }

        @Override
        public void controlSequenceDispatch(final char finalByte, final TerminalParser.Parameters parameters) {
            if (parameters.isPrivate() && finalByte != 'h' && finalByte != 'l') return;
            switch (finalByte) {
                case 'A' -> CUU(parameters); // CUU – Cursor Up
                case 'B', 'e' -> CUD(parameters); // CUD, VPR – Cursor Down
                case 'C', 'a' -> CUF(parameters); // CUF, HPR – Cursor Forward
                case 'D' -> CUB(parameters); // CUB – Cursor Backward
                case 'E' -> { // CNL – Cursor Next Line
                    CUD(parameters);
                    setCursorPos(0, y);
                }
                case 'F' -> { // CPL – Cursor Preceding Line
                    CUU(parameters);
                    setCursorPos(0, y);
                }
                case 'H', 'f' -> CUP(parameters); // CUP, HVP – Cursor Position
                case 'G', '`' -> CHA(parameters); // CHA, HPA – Cursor Character Absolute
                case 'd' -> VPA(parameters); // VPA – Line Position Absolute
                case 'I' -> tab(distance(parameters.get(0), WIDTH), 1); // CHT – Cursor Forward Tabulation
                case 'Z' -> tab(distance(parameters.get(0), WIDTH), -1); // CBT – Cursor Backward Tabulation
                case 's', 'u' -> {
                    if (parameters.count() == 1 && parameters.get(0) == 0) {
                        if (finalByte == 's') DECSC();
                        else DECRC();
                    }
                }
                case '@' -> ICH(parameters); // ICH – Insert Character
                case 'P' -> DCH(parameters); // DCH – Delete Character
                case 'X' -> ECH(parameters); // ECH – Erase Character
                case 'L' -> IL(parameters); // IL – Insert Line
                case 'M' -> DL(parameters); // DL – Delete Line
                case 'S' -> SU(parameters); // SU – Scroll Up
                case 'T' -> SD(parameters); // SD – Scroll Down
                case 'm' -> SGR(parameters); // SGR – Select Graphic Rendition
                case 'K' -> EL(parameters); // EL – Erase In Line
                case 'J' -> ED(parameters); // ED – Erase In Display
                case 'r' -> DECSTBM(parameters); // DECSTBM – Set Top and Bottom Margins
                case 'g' -> TBC(parameters); // TBC – Tabulation Clear
                case 'h' -> SM(parameters); // SM – Set Mode
                case 'l' -> RM(parameters); // RM – Reset Mode
                case 'n' -> DSR(parameters); // DSR – Device Status Report
                case 'c' -> DA(parameters); // DA – Device Attributes
            }
        }
    }

    // --------------------------------------------------------------------- //

    private void IND() {
        isWrapPending = false;
        if (y == scrollLast) {
            shiftUpOne();
        } else {
            setCursorPos(x, y + 1);
        }
    }

    private void NEL() {
        IND();
        setCursorPos(0, y);
    }

    private void RI() {
        isWrapPending = false;
        if (y == scrollFirst) {
            shiftDownOne();
        } else {
            setCursorPos(x, y - 1);
        }
    }

    private void DECSC() {
        saveCursor(savedCursor);
    }

    private void DECRC() {
        restoreCursor(savedCursor);
    }

    private void HTS() {
        if (x >= 0 && x < WIDTH) {
            tabs[x] = true;
        }
    }

    private void tab(int count, final int direction) {
        int stop = x;
        final int edge = direction > 0 ? WIDTH - 1 : 0;
        while (stop != edge && count > 0) {
            stop += direction;
            if (tabs[stop]) count--;
        }
        setCursorPos(stop, y);
    }

    private void RIS() {
        parser.reset();
        isG0Graphics = isG1Graphics = isShiftedOut = false;
        isWrapPending = false;
        scrollOffset = 0;
        modes = 0;
        privateModes = DEFAULT_PRIVATE_MODES;
        highPrivateModes = 0;
        setMode(true, Mode.ALTERNATE_SCROLL);
        savedScreen = null;
        color = DEFAULT_COLORS;
        style = DEFAULT_STYLE;
        savedCursor.reset();
        x = y = 0;
        scrollFirst = 0;
        scrollLast = HEIGHT - 1;
        clear();
        Arrays.fill(tabs, false);
        for (int i = 1; i < WIDTH; i++) {
            if (i % TAB_WIDTH == 0) {
                tabs[i] = true;
            }
        }
    }

    private void CUU(final TerminalParser.Parameters parameters) {
        final int top = y < scrollFirst ? 0 : scrollFirst;
        setCursorPos(x, Math.max(top, y - distance(parameters.get(0), HEIGHT)));
    }

    private void CUD(final TerminalParser.Parameters parameters) {
        final int bottom = y > scrollLast ? HEIGHT - 1 : scrollLast;
        setCursorPos(x, Math.min(bottom, y + distance(parameters.get(0), HEIGHT)));
    }

    private void CUF(final TerminalParser.Parameters parameters) {
        setCursorPos(x + distance(parameters.get(0), WIDTH), y);
    }

    private void CUB(final TerminalParser.Parameters parameters) {
        setCursorPos(x - distance(parameters.get(0), WIDTH), y);
    }

    private void CUP(final TerminalParser.Parameters parameters) {
        setRelativeCursorPos(Math.min(parameters.get(1), WIDTH) - 1, Math.min(parameters.get(0), HEIGHT) - 1);
    }

    private void CHA(final TerminalParser.Parameters parameters) {
        setCursorPos(Math.min(parameters.get(0), WIDTH) - 1, y);
    }

    private void VPA(final TerminalParser.Parameters parameters) {
        setRelativeCursorPos(x, Math.min(parameters.get(0), HEIGHT) - 1);
    }

    private void ICH(final TerminalParser.Parameters parameters) {
        shiftCells(clampToLineEnd(parameters));
    }

    private void DCH(final TerminalParser.Parameters parameters) {
        shiftCells(-clampToLineEnd(parameters));
    }

    private void ECH(final TerminalParser.Parameters parameters) {
        clearLine(y, x, x + clampToLineEnd(parameters));
    }

    private void IL(final TerminalParser.Parameters parameters) {
        if (y < scrollFirst || y > scrollLast) {
            return;
        }
        shiftRegion(y, scrollLast, distance(parameters.get(0), HEIGHT));
        setCursorPos(0, y);
    }

    private void DL(final TerminalParser.Parameters parameters) {
        if (y < scrollFirst || y > scrollLast) {
            return;
        }
        shiftRegion(y, scrollLast, -distance(parameters.get(0), HEIGHT));
        setCursorPos(0, y);
    }

    private void SU(final TerminalParser.Parameters parameters) {
        shiftRegion(scrollFirst, scrollLast, -distance(parameters.get(0), HEIGHT));
    }

    private void SD(final TerminalParser.Parameters parameters) {
        shiftRegion(scrollFirst, scrollLast, distance(parameters.get(0), HEIGHT));
    }

    private void SGR(final TerminalParser.Parameters parameters) {
        for (int i = 0; i < parameters.count(); i++) {
            final int sgr = parameters.get(i);
            if (sgr == SGR_FOREGROUND_EXTENDED || sgr == SGR_BACKGROUND_EXTENDED) {
                i = selectExtendedColor(i, parameters);
            } else {
                selectStyle(sgr);
            }
        }
    }

    private void EL(final TerminalParser.Parameters parameters) {
        switch (parameters.get(0)) {
            case 0 -> // From cursor to end of line
                clearLine(y, x, WIDTH);
            case 1 -> // From beginning of line to cursor
                clearLine(y, 0, x + 1);
            case 2 -> // Entire line containing cursor
                clearLine(y);
        }
    }

    private void ED(final TerminalParser.Parameters parameters) {
        switch (parameters.get(0)) {
            case 0 -> { // From cursor to end of screen
                clearLine(y, x, WIDTH);
                for (int iy = y + 1; iy < HEIGHT; iy++) {
                    clearLine(iy);
                }
            }
            case 1 -> { // From beginning of screen to cursor
                for (int iy = 0; iy < y; iy++) {
                    clearLine(iy);
                }
                clearLine(y, 0, x + 1);
            }
            case 2 -> // Entire screen
                clear();
            case 3 -> { // Scrollback
                historyStart = historySize = scrollOffset = 0;
                notifyChanged();
            }
        }
    }

    private void DECSTBM(final TerminalParser.Parameters parameters) {
        final int first = parameters.get(0) > 0 ? parameters.get(0) - 1 : 0;
        final int requested = parameters.count() > 1 && parameters.get(1) > 0 ? parameters.get(1) - 1 : HEIGHT - 1;
        final int last = Math.min(requested, HEIGHT - 1);
        if (first < last) {
            scrollFirst = first;
            scrollLast = last;
        } else { // A region that is not at least two lines tall means the whole screen.
            scrollFirst = 0;
            scrollLast = HEIGHT - 1;
        }
        setRelativeCursorPos(0, 0); // send cursor home
    }

    private void TBC(final TerminalParser.Parameters parameters) {
        switch (parameters.get(0)) {
            case 0 -> { // Clear tab at current column
                if (x >= 0 && x < WIDTH) {
                    tabs[x] = false;
                }
            }
            case 3 -> // Clear all tabs
                Arrays.fill(tabs, false);
        }
    }

    private void SM(final TerminalParser.Parameters parameters) {
        for (int i = 0; i < parameters.count(); i++) {
            final int mode = parameters.get(i);
            if (mode != 0) {
                setMode(parameters.isPrivate(), mode);
            }
            applyModeSideEffects(parameters.isPrivate(), mode);
        }
    }

    private void RM(final TerminalParser.Parameters parameters) {
        for (int i = 0; i < parameters.count(); i++) {
            final int mode = parameters.get(i);
            if (mode != 0) {
                resetMode(parameters.isPrivate(), mode);
            }
            applyModeSideEffects(parameters.isPrivate(), mode);
        }
    }

    private void DSR(final TerminalParser.Parameters parameters) {
        if (parameters.isPrivate()) {
            return;
        }

        switch (parameters.get(0)) {
            case 5 -> // Report console status
                putResponse("\033[0n"); // Ready, No malfunctions detected
            case 6 -> { // Report cursor position
                final int row = getPrivateMode(Mode.DECOM) ? y - scrollFirst + 1 : y + 1;
                putResponse(String.format(Locale.ROOT, "\033[%d;%dR", row, x + 1));
            }
        }
    }

    private void DECCOLM() {
        scrollFirst = 0;
        scrollLast = HEIGHT - 1;
        isWrapPending = false;
        setCursorPos(0, 0);
        clear();
    }

    private void DA(final TerminalParser.Parameters parameters) {
        if (parameters.isPrivate()) {
            return;
        }

        putResponse("\033[?1;0c"); // No options.
    }

    private static int distance(final int argument, final int limit) {
        return clamp(argument, 1, limit);
    }

    private static boolean isGraphicsSet(final char set) {
        return set == '0' || set == '2';
    }

    private void notifyChanged() {
        if (isDeferringChangeNotification) {
            hasDeferredChanges = true;
            return;
        }

        listeners.forEach(Listener::handleTerminalChanged);
    }

    private void saveCursor(final SavedCursor savedCursor) {
        savedCursor.x = x;
        savedCursor.y = y;
        savedCursor.color = color;
        savedCursor.style = style;
        savedCursor.isG0Graphics = isG0Graphics;
        savedCursor.isG1Graphics = isG1Graphics;
        savedCursor.isShiftedOut = isShiftedOut;
        savedCursor.isOriginMode = getPrivateMode(Mode.DECOM);
        savedCursor.isWrapPending = isWrapPending;
    }

    private void restoreCursor(final SavedCursor savedCursor) {
        color = savedCursor.color;
        style = savedCursor.style;
        isG0Graphics = savedCursor.isG0Graphics;
        isG1Graphics = savedCursor.isG1Graphics;
        isShiftedOut = savedCursor.isShiftedOut;
        if (savedCursor.isOriginMode) {
            setMode(true, Mode.DECOM);
        } else {
            resetMode(true, Mode.DECOM);
        }
        setCursorPos(savedCursor.x, savedCursor.y);
        isWrapPending = savedCursor.isWrapPending; // Placing the cursor cleared it.
    }

    private int clampToLineEnd(final TerminalParser.Parameters parameters) {
        return Math.min(distance(parameters.get(0), WIDTH), WIDTH - x);
    }

    private void executeControl(final byte value) {
        switch (value) {
            case '\007' -> hasPendingBell = true;
            case '\016' -> isShiftedOut = true; // SO – select G1 into GL
            case '\017' -> isShiftedOut = false; // SI – select G0 into GL

            case (byte) '\r' /* 015 */ -> setCursorPos(0, y);
            case (byte) '\n' /* 012 */, '\013', '\014' -> {
                if (isNewLineMode()) {
                    NEL();
                } else {
                    IND();
                }
            }
            case (byte) '\t' /* 011 */ -> tab(1, 1);
            case (byte) '\b' /* 010 */ -> setCursorPos(x - 1, y);

            default -> {}
        }
    }

    private void applyModeSideEffects(final boolean isPrivate, final int mode) {
        if (!isPrivate) {
            return;
        }
        switch (mode) {
            case Mode.DECOM -> setRelativeCursorPos(0, 0);
            case Mode.DECCOLM -> DECCOLM();
            case Mode.ALT_BUFFER, Mode.ALT_BUFFER_CLEAR, Mode.ALT_BUFFER_AND_CURSOR -> updateAltBuffer();
            case Mode.SAVE_CURSOR -> {
                if (getPrivateMode(mode)) {
                    DECSC();
                } else {
                    DECRC();
                }
            }
            default -> {}
        }
    }

    private void setMode(final boolean isPrivate, final int mode) {
        if (isPrivate && mode >= Integer.SIZE) {
            final int bit = highPrivateModeBitIndex(mode);
            if (bit >= 0) {
                highPrivateModes |= 1 << bit;
            }
        } else if (mode < Integer.SIZE) {
            if (isPrivate) {
                privateModes |= 1 << mode;
            } else {
                modes |= 1 << mode;
            }
        }
    }

    private void resetMode(final boolean isPrivate, final int mode) {
        if (isPrivate && mode >= Integer.SIZE) {
            final int bit = highPrivateModeBitIndex(mode);
            if (bit >= 0) {
                highPrivateModes &= ~(1 << bit);
            }
        } else if (mode < Integer.SIZE) {
            if (isPrivate) {
                privateModes &= ~(1 << mode);
            } else {
                modes &= ~(1 << mode);
            }
        }
    }

    private static int highPrivateModeBitIndex(final int mode) {
        return switch (mode) {
            case Mode.BRACKETED_PASTE -> 0;
            case Mode.ALT_BUFFER_CLEAR -> 1;
            case Mode.ALT_BUFFER -> 2;
            case Mode.SAVE_CURSOR -> 3;
            case Mode.ALT_BUFFER_AND_CURSOR -> 4;
            case Mode.MOUSE_TRACKING -> 5;
            case Mode.MOUSE_SGR -> 6;
            case Mode.ALTERNATE_SCROLL -> 7;
            case Mode.MOUSE_BUTTON_MOTION -> 8;
            case Mode.MOUSE_ANY_MOTION -> 9;
            default -> -1;
        };
    }

    private void updateAltBuffer() {
        final boolean wantsAltScreen = getPrivateMode(Mode.ALT_BUFFER) || getPrivateMode(Mode.ALT_BUFFER_CLEAR)
            || getPrivateMode(Mode.ALT_BUFFER_AND_CURSOR);
        boolean hasAltScreen = savedScreen != null;
        if (wantsAltScreen == hasAltScreen) {
            return;
        }

        if (wantsAltScreen) {
            scrollOffset = 0;
            final var screen = new SavedScreen();
            screen.buffer = buffer.clone();
            screen.colors = colors.clone();
            screen.styles = styles.clone();
            if (getPrivateMode(Mode.ALT_BUFFER_AND_CURSOR)) {
                screen.cursor = new SavedCursor();
                saveCursor(screen.cursor);
            }
            savedScreen = screen;
            clear();
        } else {
            final var screen = savedScreen;
            savedScreen = null;
            System.arraycopy(screen.buffer, 0, buffer, 0, buffer.length);
            System.arraycopy(screen.colors, 0, colors, 0, colors.length);
            System.arraycopy(screen.styles, 0, styles, 0, styles.length);
            if (screen.cursor != null) {
                restoreCursor(screen.cursor);
            }
            notifyChanged();
        }
    }

    private boolean getMode(final int mode) {
        return (modes & (1 << mode)) != 0;
    }

    private boolean getPrivateMode(final int mode) {
        if (mode < Integer.SIZE) {
            return (privateModes & (1 << mode)) != 0;
        }
        final int bit = highPrivateModeBitIndex(mode);
        return bit >= 0 && (highPrivateModes & (1 << bit)) != 0;
    }

    boolean isBracketedPasteMode() {
        return getPrivateMode(Mode.BRACKETED_PASTE);
    }

    public boolean isAltBufferActive() {
        return savedScreen != null;
    }

    private void putResponse(final String value) {
        for (int i = 0; i < value.length(); i++) {
            putResponse((byte) value.charAt(i));
        }
    }

    private void putResponse(final byte value) {
        if (!displayOnly) {
            putInput(value);
        }
    }

    private void selectStyle(final int sgr) {
        switch (sgr) {
            case 0 -> { // Reset / Normal
                color = DEFAULT_COLORS;
                style = DEFAULT_STYLE;
            }
            case 1 -> // Bold or increased intensity
                style |= STYLE_BOLD_MASK;
            case 2 -> // Faint or decreased intensity
                style |= STYLE_DIM_MASK;
            case 4 -> // Underscore
                style |= STYLE_UNDERLINE_MASK;
            case 5 -> // Blink
                style |= STYLE_BLINK_MASK;
            case 7 -> // Negative (reverse) image
                style |= STYLE_INVERT_MASK;
            case 8 -> // Conceal aka Hide
                style |= STYLE_HIDDEN_MASK;
            case 22 -> // Normal color or intensity
                style &= ~(STYLE_BOLD_MASK | STYLE_DIM_MASK);
            case 24 -> // Underline off
                style &= ~STYLE_UNDERLINE_MASK;
            case 25 -> // Blink off
                style &= ~STYLE_BLINK_MASK;
            case 27 -> // Reverse/invert off
                style &= ~STYLE_INVERT_MASK;
            case 28 -> // Reveal conceal off
                style &= ~STYLE_HIDDEN_MASK;
            case 30, 31, 32, 33, 34, 35, 36, 37 -> // Set foreground color
                setColor(true, sgr - 30, false);
            case 39 -> // Default foreground color
                setColor(true, Color.WHITE, false);
            case 40, 41, 42, 43, 44, 45, 46, 47 -> // –47 Set background color
                setColor(false, sgr - 40, false);
            case 49 -> // Default background color
                setColor(false, Color.BLACK, false);
            case 90, 91, 92, 93, 94, 95, 96, 97 -> // Set bright foreground color
                setColor(true, sgr - 90, true);
            case 100, 101, 102, 103, 104, 105, 106, 107 -> // Set bright background color
                setColor(false, sgr - 100, true);
        }
    }

    private int selectExtendedColor(final int index, final TerminalParser.Parameters parameters) {
        if (index + 1 >= parameters.count()) {
            return index;
        }

        final boolean isForeground = parameters.get(index) == SGR_FOREGROUND_EXTENDED;
        switch (parameters.get(index + 1)) {
            case 5 -> { // ESC[38;5;n – 256 color palette
                if (index + 2 >= parameters.count()) {
                    return parameters.count();
                }
                setColor(
                    isForeground,
                    paletteToColorIndex(parameters.get(index + 2)),
                    paletteIsBright(parameters.get(index + 2)));
                return index + 2;
            }
            case 2 -> { // ESC[38;2;r;g;b – 24 bit color
                if (index + 4 >= parameters.count()) {
                    return parameters.count();
                }
                setColor(
                    isForeground,
                    rgbToColorIndex(parameters.get(index + 2), parameters.get(index + 3), parameters.get(index + 4)),
                    false);
                return index + 4;
            }
            default -> {
                return index + 1;
            }
        }
    }

    private static int paletteToColorIndex(final int palette) {
        if (palette < 16) { // Standard and bright colors.
            return palette & COLOR_MASK;
        }
        if (palette < 232) { // 6x6x6 color cube.
            final int index = palette - 16;
            return channelToColorMask(index / 36, 3, Color.RED) | channelToColorMask(index / 6 % 6, 3, Color.GREEN)
                | channelToColorMask(index % 6, 3, Color.BLUE);
        }
        return palette - 232 < 12 ? Color.BLACK : Color.WHITE; // Grayscale ramp.
    }

    private static boolean paletteIsBright(final int palette) {
        return palette >= 8 && palette < 16;
    }

    private static int rgbToColorIndex(final int r, final int g, final int b) {
        return channelToColorMask(r, 128, Color.RED) | channelToColorMask(g, 128, Color.GREEN)
            | channelToColorMask(b, 128, Color.BLUE);
    }

    private static int channelToColorMask(final int value, final int threshold, final int mask) {
        return value >= threshold ? mask : 0;
    }

    private void setColor(final boolean isForeground, final int value, final boolean isBright) {
        if (isForeground) {
            color = (byte) ((color & ~((COLOR_MASK << COLOR_FOREGROUND_SHIFT) | COLOR_FOREGROUND_BRIGHT_MASK))
                | (value << COLOR_FOREGROUND_SHIFT)
                | (isBright ? COLOR_FOREGROUND_BRIGHT_MASK : 0));
        } else {
            color = (byte) ((color & ~COLOR_BACKGROUND_MASK) | value | (isBright ? COLOR_BACKGROUND_BRIGHT_MASK : 0));
        }
    }

    private void setRelativeCursorPos(final int x, final int y) {
        if (getPrivateMode(Mode.DECOM)) {
            setCursorPos(x, clamp(scrollFirst + y, scrollFirst, scrollLast));
        } else {
            setCursorPos(x, y);
        }
    }

    private void setCursorPos(final int x, final int y) {
        this.x = clamp(x, 0, WIDTH - 1);
        this.y = clamp(y, 0, HEIGHT - 1);
        isWrapPending = false;
    }

    private void putChar(final char ch) {
        if (Character.isISOControl(ch)) {
            return;
        }

        final char glyph = isGraphicsCharacter(ch) ? (char) (ch - ACS_FIRST) : ch;

        if (isWrapPending && getPrivateMode(Mode.DECAWM)) {
            NEL();
        }

        if (getMode(Mode.IRM) && x < WIDTH - 1) shiftCells(1);
        setChar(x, y, glyph);
        if (x < WIDTH - 1) {
            x++;
        } else {
            isWrapPending = true;
        }
    }

    private boolean isGraphicsCharacter(final char ch) {
        return ch >= ACS_FIRST && ch <= ACS_LAST && (isShiftedOut ? isG1Graphics : isG0Graphics);
    }

    private void setChar(final int x, final int y, final char ch) {
        final int index = x + y * WIDTH;
        if (buffer[index] == ch && colors[index] == color && styles[index] == style) {
            return;
        }

        buffer[index] = ch;
        colors[index] = color;
        styles[index] = style;
        notifyChanged();
    }

    private byte eraseColor() {
        return (byte) ((DEFAULT_COLORS & ~COLOR_BACKGROUND_MASK) | (color & COLOR_BACKGROUND_MASK));
    }

    private void clear() {
        Arrays.fill(buffer, ' ');
        Arrays.fill(colors, eraseColor());
        Arrays.fill(styles, DEFAULT_STYLE);
        notifyChanged();
    }

    private void clearLine(final int y) {
        clearLine(y, 0, WIDTH);
    }

    private void clearLine(final int y, final int fromIndex, final int toIndex) {
        Arrays.fill(buffer, y * WIDTH + fromIndex, y * WIDTH + toIndex, ' ');
        Arrays.fill(colors, y * WIDTH + fromIndex, y * WIDTH + toIndex, eraseColor());
        Arrays.fill(styles, y * WIDTH + fromIndex, y * WIDTH + toIndex, DEFAULT_STYLE);
        notifyChanged();
    }

    private void shiftUpOne() {
        if (scrollFirst == 0 && !isAltBufferActive()) {
            pushHistory();
        }
        shiftLines(scrollFirst + 1, scrollLast, -1);
    }

    private void pushHistory() {
        if (historyLimit() <= 0) {
            return;
        }
        ensureCapacity(Math.min(historyLimit(), historySize + 1));
        assert historyBuffer != null && historyColors != null && historyStyles != null;

        final int capacity = historyBuffer.length / WIDTH;
        final int row;
        if (historySize < capacity) {
            row = (historyStart + historySize) % capacity;
            historySize++;
        } else {
            row = historyStart;
            historyStart = (historyStart + 1) % capacity;
        }

        System.arraycopy(buffer, 0, historyBuffer, row * WIDTH, WIDTH);
        System.arraycopy(colors, 0, historyColors, row * WIDTH, WIDTH);
        System.arraycopy(styles, 0, historyStyles, row * WIDTH, WIDTH);
        if (historyLineCount < Long.MAX_VALUE) {
            historyLineCount++;
        }

        if (scrollOffset > 0) {
            scrollOffset = Math.min(scrollOffset + 1, historySize);
        }
    }

    // A mostly idle terminal only allocates a page of history. Grow before wrapping so the ring stays in order.
    private static int initialCapacity(final int count) {
        return Math.min(historyLimit(), Math.max(SNAPSHOT_ROWS, count));
    }

    private void ensureCapacity(final int count) {
        if (historyBuffer == null) {
            allocateHistory(initialCapacity(count));
            return;
        }
        final int oldCapacity = historyBuffer.length / WIDTH;
        if (count <= oldCapacity) {
            return;
        }
        final Scrollback old = getScrollback();
        allocateHistory(Math.min(historyLimit(), Math.max(count, oldCapacity * 2)));
        System.arraycopy(old.buffer, 0, historyBuffer, 0, old.buffer.length);
        System.arraycopy(old.colors, 0, historyColors, 0, old.colors.length);
        System.arraycopy(old.styles, 0, historyStyles, 0, old.styles.length);
        historyStart = 0;
    }

    private void allocateHistory(final int capacity) {
        if (historyBuffer == null || historyBuffer.length != capacity * WIDTH) {
            historyBuffer = new char[capacity * WIDTH];
            historyColors = new byte[capacity * WIDTH];
            historyStyles = new byte[capacity * WIDTH];
        }
    }

    private boolean setScrollOffset(final int value) {
        if (value == scrollOffset) {
            return false;
        }

        scrollOffset = value;
        notifyChanged();
        return true;
    }

    private String getScrollTag() {
        final long key = (long) scrollOffset << Integer.SIZE | historySize;
        if (key != scrollTagKey) {
            scrollTagKey = key;
            scrollTag = "[" + scrollOffset + "/" + historySize + "]";
        }
        return scrollTag;
    }

    private void shiftDownOne() {
        shiftLines(scrollFirst, scrollLast - 1, 1);
    }

    private void shiftCells(final int count) {
        final int rowIndex = y * WIDTH;
        final int moved = WIDTH - x - Math.abs(count);
        if (count > 0) {
            if (moved > 0) {
                System.arraycopy(buffer, rowIndex + x, buffer, rowIndex + x + count, moved);
                System.arraycopy(colors, rowIndex + x, colors, rowIndex + x + count, moved);
                System.arraycopy(styles, rowIndex + x, styles, rowIndex + x + count, moved);
            }
            clearLine(y, x, x + count);
        } else if (count < 0) {
            if (moved > 0) {
                System.arraycopy(buffer, rowIndex + x - count, buffer, rowIndex + x, moved);
                System.arraycopy(colors, rowIndex + x - count, colors, rowIndex + x, moved);
                System.arraycopy(styles, rowIndex + x - count, styles, rowIndex + x, moved);
            }
            clearLine(y, WIDTH + count, WIDTH);
        }
    }

    private void shiftRegion(final int firstLine, final int lastLine, final int count) {
        if (Math.abs(count) >= lastLine - firstLine + 1) {
            for (int iy = firstLine; iy <= lastLine; iy++) {
                clearLine(iy);
            }
        } else if (count > 0) {
            shiftLines(firstLine, lastLine - count, count);
        } else if (count < 0) {
            shiftLines(firstLine - count, lastLine, count);
        }
    }

    private void shiftLines(final int firstLine, final int lastLine, final int count) {
        if (count == 0) {
            return;
        }

        final int srcIndex = firstLine * WIDTH;
        final int charCount = (lastLine + 1) * WIDTH - srcIndex;
        final int dstIndex = srcIndex + count * WIDTH;

        System.arraycopy(buffer, srcIndex, buffer, dstIndex, charCount);
        System.arraycopy(colors, srcIndex, colors, dstIndex, charCount);
        System.arraycopy(styles, srcIndex, styles, dstIndex, charCount);

        final int clearIndex = count > 0 ? srcIndex : (dstIndex + charCount);
        final int clearCount = Math.abs(count * WIDTH);
        Arrays.fill(buffer, clearIndex, clearIndex + clearCount, ' ');
        Arrays.fill(colors, clearIndex, clearIndex + clearCount, eraseColor());
        Arrays.fill(styles, clearIndex, clearIndex + clearCount, DEFAULT_STYLE);

        notifyChanged();
    }
}
