/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.terminal;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;

import org.junit.Test;
import org.lwjgl.input.Keyboard;

import li.cil.oc2.terminal.Terminal;

public class TerminalInputTest {

    @Test
    public void returnFollowsLineMode() {
        final Terminal terminal = new Terminal();
        assertArrayEquals(bytes("\r"), TerminalInput.sequence(terminal, '\r', Keyboard.KEY_RETURN, 0));
        terminal.put(bytes("\033[20h"));
        assertArrayEquals(bytes("\r\n"), TerminalInput.sequence(terminal, '\r', Keyboard.KEY_RETURN, 0));
        assertArrayEquals(bytes("\r\n"), TerminalInput.sequence(terminal, '\r', Keyboard.KEY_NUMPADENTER, 0));
    }

    @Test
    public void modifiersAndApplicationKeysUseLwjgl2Scancodes() {
        final Terminal terminal = new Terminal();
        assertArrayEquals(bytes("\033[A"), TerminalInput.sequence(terminal, '\0', Keyboard.KEY_UP, 0));
        terminal.put(bytes("\033[?1h"));
        assertArrayEquals(bytes("\033OA"), TerminalInput.sequence(terminal, '\0', Keyboard.KEY_UP, 0));
        assertArrayEquals(bytes("\033[1;5D"), TerminalInput.sequence(terminal, '\0', Keyboard.KEY_LEFT, 4));
        assertArrayEquals(bytes("\033[24;2~"), TerminalInput.sequence(terminal, '\0', Keyboard.KEY_F12, 1));
        assertArrayEquals(bytes("\003"), TerminalInput.sequence(terminal, '\0', Keyboard.KEY_C, 4));
        assertArrayEquals(bytes("\032"), TerminalInput.sequence(terminal, '\0', Keyboard.KEY_Z, 4));
        assertArrayEquals(bytes("\033A"), TerminalInput.sequence(terminal, '\0', Keyboard.KEY_A, 3));
        assertArrayEquals(bytes("\033é"), TerminalInput.sequence(terminal, 'é', Keyboard.KEY_E, 2));
        assertArrayEquals(bytes("\033!"), TerminalInput.sequence(terminal, '!', Keyboard.KEY_1, 3));
        assertArrayEquals(bytes("€"), TerminalInput.sequence(terminal, '€', Keyboard.KEY_E, 6));
        assertArrayEquals(bytes("中"), TerminalInput.sequence(terminal, '中', Keyboard.KEY_NONE, 0));
    }

    @Test
    public void inputMethodCommitsSupplementaryTextAsOneUtf8Sequence() {
        Terminal terminal = new Terminal();
        terminal.put(bytes("\033[?2004h"));
        TerminalInput.Text input = new TerminalInput.Text();
        assertArrayEquals(bytes("中"), input.type(terminal, '中', Keyboard.KEY_NONE));
        assertEquals(0, input.type(terminal, '\uD83D', Keyboard.KEY_NONE).length);
        assertEquals(0, new TerminalInput.Text().type(terminal, '\uDCBB', Keyboard.KEY_NONE).length);
        assertArrayEquals(bytes("\uD83D\uDCBB"), input.type(terminal, '\uDCBB', Keyboard.KEY_NONE));
    }

    @Test
    public void mouseCoordinatesAndWheelUseGuestMode() {
        final Terminal terminal = new Terminal();
        assertEquals(0, TerminalInput.mouse(terminal, 1, true, 0, 0).length);
        terminal.put(bytes("\033[?1000;1006h"));
        assertArrayEquals(bytes("\033[<2;80;24M"), TerminalInput.mouse(terminal, 1, true, 79, 23));
        assertArrayEquals(bytes("\033[<1;1;1m"), TerminalInput.mouse(terminal, 2, false, 0, 0));
        assertArrayEquals(bytes("\033[<64;1;1M"), TerminalInput.wheel(terminal, 120, 0, 0));
        assertEquals(0, TerminalInput.mouse(terminal, 1, true, 80, 23).length);
        terminal.put(bytes("\033[?1000l\033[?1049h"));
        assertArrayEquals(bytes("\033[B\033[B\033[B"), TerminalInput.wheel(terminal, -120, 0, 0));
    }

    @Test
    public void normalTrackingReportsOnlyButtonChanges() {
        Terminal terminal = new Terminal();
        terminal.put(bytes("\033[?1000;1006h"));
        TerminalInput.Pointer pointer = new TerminalInput.Pointer();
        assertArrayEquals(bytes("\033[<0;1;2M"), pointer.button(terminal, 0, true, 0, 1));
        assertEquals(0, pointer.button(terminal, 0, true, 0, 1).length);
        assertEquals(0, pointer.motion(terminal, 1, 1).length);
        assertArrayEquals(bytes("\033[<0;2;2m"), pointer.button(terminal, 0, false, 1, 1));
        assertEquals(0, pointer.release(terminal).length);
    }

    @Test
    public void dragTrackingReportsOneMovePerCellAndIncludesShortDrags() {
        Terminal terminal = new Terminal();
        terminal.put(bytes("\033[?1002;1006h"));
        TerminalInput.Pointer pointer = new TerminalInput.Pointer();
        assertEquals(0, pointer.motion(terminal, 2, 1).length);
        assertArrayEquals(bytes("\033[<2;3;2M"), pointer.button(terminal, 1, true, 2, 1));
        assertEquals(0, pointer.motion(terminal, 2, 1).length);
        assertArrayEquals(bytes("\033[<34;4;2M"), pointer.motion(terminal, 3, 1));
        assertEquals(0, pointer.motion(terminal, 3, 1).length);
        assertArrayEquals(bytes("\033[<2;4;2m"), pointer.button(terminal, 1, false, 3, 1));
        pointer.button(terminal, 0, true, 3, 2);
        assertArrayEquals(bytes("\033[<32;5;3M\033[<0;5;3m"), pointer.button(terminal, 0, false, 4, 2));
    }

    @Test
    public void motionTrackingSurvivesSnapshotsAndDoesNotInterruptScrollback() {
        Terminal server = new Terminal();
        for (int i = 0; i < Terminal.HEIGHT; i++) server.put(bytes("x\r\n"));
        server.put(bytes("\033[?1003;1006h"));
        Terminal terminal = new Terminal();
        assertTrue(terminal.restore(server.snapshot()));
        TerminalInput.Pointer pointer = new TerminalInput.Pointer();
        assertArrayEquals(bytes("\033[<35;1;2M"), pointer.motion(terminal, 0, 1));
        assertEquals(0, pointer.motion(terminal, 0, 1).length);
        terminal.scrollBy(1);
        assertEquals(0, pointer.motion(terminal, 0, 2).length);
        assertEquals(1, terminal.getScrollOffset());
        pointer.button(terminal, 0, true, 0, 2);
        assertEquals(0, terminal.getScrollOffset());
    }

    @Test
    public void lossOfFocusReleasesOnlyThisViewsButtons() {
        Terminal terminal = new Terminal();
        terminal.put(bytes("\033[?1002;1006h"));
        TerminalInput.Pointer pointer = new TerminalInput.Pointer();
        pointer.button(terminal, 0, true, 1, 2);
        pointer.button(terminal, 2, true, 2, 3);
        assertEquals(0, new TerminalInput.Pointer().release(terminal).length);
        assertArrayEquals(bytes("\033[<0;3;4m\033[<1;3;4m"), pointer.release(terminal));
        assertEquals(0, pointer.release(terminal).length);
        pointer.button(terminal, 0, true, 1, 2);
        terminal.put(bytes("\033[?1002l"));
        assertEquals(0, pointer.release(terminal).length);
        terminal.put(bytes("\033[?1002h"));
        assertEquals(0, pointer.motion(terminal, 0, 0).length);
    }

    private static byte[] bytes(final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
