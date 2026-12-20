/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.terminal;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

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
        assertArrayEquals(bytes("€"), TerminalInput.sequence(terminal, '€', Keyboard.KEY_E, 6));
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

    private static byte[] bytes(final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
