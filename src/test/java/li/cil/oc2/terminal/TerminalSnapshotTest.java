package li.cil.oc2.terminal;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import li.cil.oc2.Config;

public class TerminalSnapshotTest {

    @Test
    public void historyPagesRemainAlignedAsMoreOutputArrives() {
        final Terminal host = new Terminal();
        final Terminal display = new Terminal();
        writeLines(host, 256);
        final byte[] snapshot = host.snapshot();
        assertTrue(snapshot.length <= 28 * 1024);
        assertTrue(display.restore(snapshot));
        assertEquals(64, display.getScrollbackSize());
        display.scrollBy(64);
        final long anchor = display.getScrollAnchor();
        final byte[] page = host.historyBefore(display.oldestLine());
        assertTrue(page.length <= 21 * 1024);
        writeLines(host, 3);
        writeLines(display, 3);
        assertTrue(display.prependHistory(page));
        assertFalse(display.prependHistory(page));
        assertEquals(anchor, display.getScrollAnchor());
        while (display.oldestLine() > 0) {
            assertTrue(display.prependHistory(host.historyBefore(display.oldestLine())));
        }
        assertEquals(0, host.historyBefore(display.oldestLine()).length);
        assertArrayEquals(host.getScrollback().buffer, display.getScrollback().buffer);
        assertArrayEquals(host.getScrollback().colors, display.getScrollback().colors);
        assertArrayEquals(host.getScrollback().styles, display.getScrollback().styles);
    }

    @Test
    public void alternateBufferAndMidEscapeStateSurviveSnapshotAndDelta() {
        final Terminal host = new Terminal();
        final Terminal display = new Terminal();
        writeLines(host, 100);
        write(host, "\033[?1049h\033[H\033[1;3");
        final byte[] snapshot = host.snapshot();
        assertTrue(snapshot.length <= 28 * 1024);
        assertTrue(display.restore(snapshot));
        write(display, "1m汉字\033[6n");
        assertTrue(display.isAltBufferActive());
        assertTrue(Terminal.isBold(display.getCell(0)));
        assertEquals(1, Terminal.getForegroundColorIndex(display.getCell(0)));
        assertEquals('汉', Terminal.getCharacter(display.getCell(0)));
        assertEquals('字', Terminal.getCharacter(display.getCell(1)));
        assertEquals(0, display.drainInput().length);
        write(host, "1m汉字\033[6n");
        assertArrayEquals(bytes("\033[1;3R"), host.drainInput());
        write(display, "\033[?1049l");
        write(host, "\033[?1049l");
        assertArrayEquals(host.snapshot(0), display.snapshot(0));
    }

    @Test
    public void malformedSnapshotsDoNotReplaceLiveState() {
        final Terminal terminal = new Terminal();
        writeLines(terminal, 40);
        final byte[] valid = terminal.snapshot();
        final byte[] bad = valid.clone();
        bad[0] ^= 1;
        assertFalse(terminal.restore(bad));
        assertFalse(terminal.restore(Arrays.copyOf(valid, valid.length - 1)));
        assertFalse(terminal.restore(Arrays.copyOf(valid, valid.length + 1)));
        assertFalse(terminal.restore(new byte[0]));
        assertFalse(terminal.prependHistory(new byte[9]));
        assertFalse(terminal.prependHistory(new byte[28 * 1024]));
        assertArrayEquals(valid, terminal.snapshot());
    }

    @Test
    public void badNbtTypesCannotCrashChunkLoading() {
        final Terminal host = new Terminal();
        final NBTTagCompound tag = new NBTTagCompound();
        tag.setString("oc2Terminal", "wrong type");
        host.read(tag);
        assertEquals(0, host.getCursorX());
        write(host, "OK");
        host.write(tag);
        tag.setInteger("oc2TerminalInput", 123);
        host.reset();
        host.read(tag);
        assertEquals(2, host.getCursorX());
        assertEquals(0, host.drainInput().length);
    }

    @Test
    public void persistedHistoryHandlesRingWrapAndConfigReduction() {
        final int original = Config.terminalScrollbackLines;
        try {
            Config.terminalScrollbackLines = 135;
            final Terminal host = new Terminal();
            writeLines(host, 514);
            host.scrollBy(132);
            write(host, "\033[5n");
            final NBTTagCompound tag = new NBTTagCompound();
            host.write(tag);
            final Terminal restored = new Terminal();
            restored.read(tag);
            assertArrayEquals(host.snapshot(4000), restored.snapshot(4000));
            assertArrayEquals(bytes("\033[0n"), restored.drainInput());
            assertArrayEquals(bytes("\033[0n"), host.drainInput());
            Config.terminalScrollbackLines = 8;
            restored.read(tag);
            assertEquals(8, restored.getScrollOffset());
            assertEquals(8, restored.getScrollbackSize());
            assertArrayEquals(host.snapshot(8), restored.snapshot(8));
            Config.terminalScrollbackLines = 0;
            restored.read(tag);
            assertEquals(0, restored.getScrollOffset());
            assertEquals(0, restored.getScrollbackSize());
            assertArrayEquals(host.snapshot(0), restored.snapshot(0));
        } finally {
            Config.terminalScrollbackLines = original;
        }
    }

    @Test
    public void chunkSaveBoundsHistoryWithoutChangingLivePagingOrLegacyReads() throws IOException {
        final int original = Config.terminalScrollbackLines;
        try {
            Config.terminalScrollbackLines = 4000;
            final Terminal host = new Terminal();
            writeLines(host, 4200);
            host.scrollBy(4000);
            final byte[] complete = host.snapshot(4000);
            final Terminal restored = reloadBounded(host);
            assertEquals(167, restored.getScrollbackSize());
            assertEquals(restored.oldestLine(), restored.getScrollAnchor());
            assertArrayEquals(host.snapshot(167), restored.snapshot(4000));
            assertArrayEquals(complete, host.snapshot(4000));

            final Terminal display = new Terminal();
            assertTrue(display.restore(host.snapshot()));
            while (display.oldestLine() > host.oldestLine()) {
                assertTrue(display.prependHistory(host.historyBefore(display.oldestLine())));
            }
            display.scrollBy(4000);
            assertArrayEquals(complete, display.snapshot(4000));

            final NBTTagCompound legacy = new NBTTagCompound();
            legacy.setByteArray("oc2Terminal", complete);
            restored.read(legacy);
            assertArrayEquals(complete, restored.snapshot(4000));
            assertArrayEquals(host.snapshot(167), reloadBounded(restored).snapshot(4000));
        } finally {
            Config.terminalScrollbackLines = original;
        }
    }

    @Test
    public void fullInputAndAlternateScreenSurviveBudgetedChunkSaveMidEscape() throws IOException {
        final Terminal host = new Terminal();
        writeLines(host, 300);
        write(host, "\033[5;13Hmain\033[?1049h\033[Halt\033[1;3");
        final byte[] input = new byte[4096];
        for (int i = 0; i < input.length; i++) input[i] = (byte) i;
        host.putInput(ByteBuffer.wrap(input));
        final Terminal restored = reloadBounded(host);
        assertTrue(restored.isAltBufferActive());
        assertEquals(143, restored.getScrollbackSize());
        assertArrayEquals(host.snapshot(143), restored.snapshot(4000));
        assertArrayEquals(input, restored.drainInput());
        assertArrayEquals(input, host.drainInput());
        write(restored, "1m汉\033[6n");
        assertEquals('汉', Terminal.getCharacter(restored.getCell(3)));
        assertTrue(Terminal.isBold(restored.getCell(3)));
        assertEquals(1, Terminal.getForegroundColorIndex(restored.getCell(3)));
        assertArrayEquals(bytes("\033[1;5R"), restored.drainInput());
        write(restored, "\033[?1049l");
        write(host, "1m汉\033[6n\033[?1049l");
        assertArrayEquals(host.snapshot(143), restored.snapshot(4000));
    }

    private static Terminal reloadBounded(final Terminal host) throws IOException {
        final NBTTagCompound tag = new NBTTagCompound();
        host.write(tag);
        final ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        CompressedStreamTools.write(tag, new DataOutputStream(encoded));
        assertTrue(encoded.size() <= 64 * 1024);
        final Terminal restored = new Terminal();
        restored.read(CompressedStreamTools.read(new DataInputStream(new ByteArrayInputStream(encoded.toByteArray()))));
        return restored;
    }

    @Test
    public void aSplitThreeByteCodepointSurvivesTransportAndNbt() {
        final Terminal host = new Terminal();
        final Terminal display = new Terminal();
        final byte[] character = bytes("龙");
        host.putOutput(character[0]);
        final NBTTagCompound tag = new NBTTagCompound();
        host.write(tag);
        host.reset();
        host.read(tag);
        host.putOutput(character[1]);
        assertTrue(display.restore(host.snapshot()));
        display.putOutput(character[2]);
        assertEquals('龙', Terminal.getCharacter(display.getCell(0)));
        assertEquals(1, display.getCursorX());
    }

    @Test
    public void boundedPasteDoesNotSplitUtf8() {
        final Terminal terminal = new Terminal();
        write(terminal, "\033[?2004h");
        terminal.putPaste("猫".repeat(4096));
        final byte[] data = terminal.drainInput();
        assertTrue(data.length <= 4096);
        final String text = new String(data, StandardCharsets.UTF_8);
        assertFalse(text.contains("\uFFFD"));
        assertTrue(text.endsWith("\033[201~"));
    }

    private static void writeLines(final Terminal terminal, final int count) {
        for (int i = 0; i < count; ++i) {
            write(terminal, "\033[3" + i % 8 + "m第" + i + "行\033[0m\r\n");
        }
    }

    private static void write(final Terminal terminal, final String text) {
        terminal.put(bytes(text));
    }

    private static byte[] bytes(final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
