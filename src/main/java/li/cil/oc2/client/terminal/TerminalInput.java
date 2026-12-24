/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.terminal;

import java.nio.charset.StandardCharsets;

import net.minecraft.client.gui.GuiScreen;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.terminal.Terminal;

/** Translates 1.7.10 LWJGL 2 events into the byte stream expected by OC2's serial console. */
@SideOnly(Side.CLIENT)
public final class TerminalInput {

    private static final byte[] EMPTY = new byte[0];
    private static final int SCROLL_LINES = 3;
    private static final int SHIFT = 1;
    private static final int ALT = 2;
    private static final int CONTROL = 4;

    private TerminalInput() {}

    /** LWJGL 2 delivers committed IME text as UTF-16 code units, sometimes with a modifier still down. */
    public static final class Text {

        private char highSurrogate;

        public byte[] type(Terminal terminal, char typedChar, int keyCode) {
            char previous = highSurrogate;
            highSurrogate = 0;
            if (Character.isHighSurrogate(typedChar)) {
                highSurrogate = typedChar;
                return EMPTY;
            }
            if (Character.isLowSurrogate(typedChar)) {
                if (previous == 0) return EMPTY;
                bottom(terminal);
                return bytes(new String(new char[] { previous, typedChar }));
            }
            if (keyCode == Keyboard.KEY_NONE && !Character.isISOControl(typedChar)) {
                bottom(terminal);
                return bytes(String.valueOf(typedChar));
            }
            return key(terminal, typedChar, keyCode);
        }
    }

    public static byte[] key(final Terminal terminal, final char typedChar, final int keyCode) {
        int modifiers = 0;
        if (GuiScreen.isShiftKeyDown()) {
            modifiers |= SHIFT;
        }
        if (GuiScreen.isCtrlKeyDown() || Keyboard.isKeyDown(Keyboard.KEY_LCONTROL)
            || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL)) {
            modifiers |= CONTROL;
        }
        if (Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU)) {
            modifiers |= ALT;
        }
        if ((modifiers & (CONTROL | ALT)) == CONTROL && keyCode == Keyboard.KEY_V) {
            return paste(terminal, GuiScreen.getClipboardString());
        }
        if (modifiers == SHIFT && (keyCode == Keyboard.KEY_PRIOR || keyCode == Keyboard.KEY_NEXT)
            && !terminal.isAltBufferActive()
            && terminal.getScrollbackSize() > 0) {
            terminal.scrollBy(keyCode == Keyboard.KEY_PRIOR ? Terminal.HEIGHT : -Terminal.HEIGHT);
            return EMPTY;
        }
        final byte[] sequence = sequence(terminal, typedChar, keyCode, modifiers);
        if (sequence.length != 0) {
            bottom(terminal);
        }
        return sequence;
    }

    static byte[] sequence(final Terminal terminal, final char typedChar, final int key, final int modifiers) {
        final int parameter = 1 + modifiers;
        switch (key) {
            case Keyboard.KEY_RETURN, Keyboard.KEY_NUMPADENTER:
                return bytes(terminal.isNewLineMode() ? "\r\n" : "\r");
            case Keyboard.KEY_TAB:
                return bytes((modifiers & SHIFT) == 0 ? "\t" : "\033[Z");
            case Keyboard.KEY_BACK:
                return bytes((modifiers & ALT) == 0 ? "\b" : "\033\b");
            case Keyboard.KEY_ESCAPE:
                return bytes("\033");
            default:
                break;
        }

        final char arrow = switch (key) {
            case Keyboard.KEY_UP -> 'A';
            case Keyboard.KEY_DOWN -> 'B';
            case Keyboard.KEY_RIGHT -> 'C';
            case Keyboard.KEY_LEFT -> 'D';
            default -> 0;
        };
        if (arrow != 0) {
            if (parameter == 1) {
                return bytes((terminal.isCursorKeyApplicationMode() ? "\033O" : "\033[") + arrow);
            }
            return bytes("\033[1;" + parameter + arrow);
        }
        final int code = switch (key) {
            case Keyboard.KEY_HOME -> 1;
            case Keyboard.KEY_INSERT -> 2;
            case Keyboard.KEY_DELETE -> 3;
            case Keyboard.KEY_END -> 4;
            case Keyboard.KEY_PRIOR -> 5;
            case Keyboard.KEY_NEXT -> 6;
            case Keyboard.KEY_F1 -> 11;
            case Keyboard.KEY_F2 -> 12;
            case Keyboard.KEY_F3 -> 13;
            case Keyboard.KEY_F4 -> 14;
            case Keyboard.KEY_F5 -> 15;
            case Keyboard.KEY_F6 -> 17;
            case Keyboard.KEY_F7 -> 18;
            case Keyboard.KEY_F8 -> 19;
            case Keyboard.KEY_F9 -> 20;
            case Keyboard.KEY_F10 -> 21;
            case Keyboard.KEY_F11 -> 23;
            case Keyboard.KEY_F12 -> 24;
            default -> 0;
        };
        if (code != 0) {
            return bytes(parameter == 1 ? "\033[" + code + "~" : "\033[" + code + ";" + parameter + "~");
        }
        // AltGr may set both CTRL and ALT. Preserve the character from the user's keyboard in that case.
        if ((modifiers & (CONTROL | ALT)) == CONTROL) {
            final char letter = letter(key);
            if (letter != 0) {
                return new byte[] { (byte) (letter - 'a' + 1) };
            }
            return switch (key) {
                case Keyboard.KEY_SPACE, Keyboard.KEY_2 -> new byte[] { 0 };
                case Keyboard.KEY_LBRACKET -> bytes("\033");
                case Keyboard.KEY_BACKSLASH -> bytes("\034");
                case Keyboard.KEY_RBRACKET -> bytes("\035");
                case Keyboard.KEY_6 -> bytes("\036");
                case Keyboard.KEY_MINUS -> bytes("\037");
                default -> EMPTY;
            };
        }
        if ((modifiers & (CONTROL | ALT)) == ALT) {
            if (!Character.isISOControl(typedChar)) return bytes("\033" + typedChar);
            // Some platforms suppress characters for Alt shortcuts. Fall back only in that case.
            final char letter = letter(key);
            if (letter != 0) {
                return bytes("\033" + ((modifiers & SHIFT) == 0 ? letter : Character.toUpperCase(letter)));
            }
        }
        return Character.isISOControl(typedChar) ? EMPTY : bytes(String.valueOf(typedChar));
    }

    // LWJGL 2's PC scan codes are contiguous within each row, not in alphabetic order.
    private static char letter(final int key) {
        if (key >= Keyboard.KEY_Q && key <= Keyboard.KEY_P) {
            return "qwertyuiop".charAt(key - Keyboard.KEY_Q);
        }
        if (key >= Keyboard.KEY_A && key <= Keyboard.KEY_L) {
            return "asdfghjkl".charAt(key - Keyboard.KEY_A);
        }
        if (key >= Keyboard.KEY_Z && key <= Keyboard.KEY_M) {
            return "zxcvbnm".charAt(key - Keyboard.KEY_Z);
        }
        return 0;
    }

    public static byte[] paste(final Terminal terminal, final String text) {
        if (text == null || text.isEmpty()) {
            return EMPTY;
        }
        bottom(terminal);
        terminal.putPaste(text);
        return terminal.drainInput();
    }

    public static byte[] mouse(final Terminal terminal, final int button, final boolean pressed, final int column,
        final int row) {
        if (!terminal.isMouseReportingEnabled() || button < 0 || button > 2 || !inside(column, row)) {
            return EMPTY;
        }
        bottom(terminal);
        terminal.putMouseEvent(reportedButton(button), column, row, pressed);
        return terminal.drainInput();
    }

    private static int reportedButton(final int button) {
        return button == 0 ? 0 : 3 - button;
    }

    /** Mouse state belongs to this view, never to the machine shared by several players. */
    public static final class Pointer {

        private int buttons;
        private int lastCell = -1;

        public byte[] button(Terminal terminal, int button, boolean down, int column, int row) {
            if (!terminal.isMouseReportingEnabled()) return release(terminal);
            if (button < 0 || button > 2 || !inside(column, row)) return EMPTY;
            int bit = 1 << button;
            if (((buttons & bit) != 0) == down) return EMPTY;
            int cell = row * Terminal.WIDTH + column;
            // A short drag can start and end between ticks. Queue its last move with the release.
            if (!down && cell != lastCell && terminal.isMouseMotionReportingEnabled(true)) {
                terminal.putMouseEvent(32 | reportedButton(button), column, row, true);
            }
            buttons ^= bit;
            lastCell = cell;
            return mouse(terminal, button, down, column, row);
        }

        public byte[] motion(Terminal terminal, int column, int row) {
            if (!terminal.isMouseReportingEnabled()) return release(terminal);
            if (!inside(column, row) || !terminal.isMouseMotionReportingEnabled(buttons != 0)) return EMPTY;
            if (buttons == 0 && terminal.getScrollOffset() > 0) return EMPTY;
            int cell = row * Terminal.WIDTH + column;
            if (cell == lastCell) return EMPTY;
            lastCell = cell;
            int button = buttons == 0 ? 3 : reportedButton(Integer.numberOfTrailingZeros(buttons));
            bottom(terminal);
            terminal.putMouseEvent(32 | button, column, row, true);
            return terminal.drainInput();
        }

        public byte[] release(Terminal terminal) {
            int held = buttons;
            buttons = 0;
            int cell = lastCell;
            lastCell = -1;
            if (held == 0 || !terminal.isMouseReportingEnabled()) return EMPTY;
            for (int i = 0; i < 3; i++) {
                if ((held & 1 << i) != 0) {
                    terminal.putMouseEvent(reportedButton(i), cell % Terminal.WIDTH, cell / Terminal.WIDTH, false);
                }
            }
            return terminal.drainInput();
        }
    }

    public static byte[] wheel(final Terminal terminal, final int delta, final int column, final int row) {
        if (delta == 0 || !inside(column, row)) {
            return EMPTY;
        }
        if (terminal.isMouseReportingEnabled()) {
            bottom(terminal);
            terminal.putMouseEvent(delta > 0 ? 64 : 65, column, row, true);
        } else if (!terminal.putScroll(delta > 0, SCROLL_LINES) && !terminal.isAltBufferActive()) {
            terminal.scrollBy(delta > 0 ? SCROLL_LINES : -SCROLL_LINES);
        }
        return terminal.drainInput();
    }

    private static boolean inside(final int column, final int row) {
        return column >= 0 && column < Terminal.WIDTH && row >= 0 && row < Terminal.HEIGHT;
    }

    private static void bottom(final Terminal terminal) {
        terminal.scrollBy(-terminal.getScrollOffset());
    }

    private static byte[] bytes(final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
