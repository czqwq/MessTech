/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.projector;

import org.lwjgl.input.Keyboard;

import li.cil.sedna.evdev.EvdevKeys;

/** Converts physical LWJGL 2 keys to the Linux input codes advertised by Sedna's VirtIO keyboard. */
public final class KeyboardMap {

    private KeyboardMap() {}

    public static int toLinux(int lwjglKeyCode) {
        // The base AT set 1 scan codes are shared by LWJGL 2 and evdev. Extended keys differ.
        if (lwjglKeyCode >= Keyboard.KEY_ESCAPE && lwjglKeyCode <= Keyboard.KEY_DECIMAL) return lwjglKeyCode;
        return switch (lwjglKeyCode) {
            case Keyboard.KEY_F11 -> EvdevKeys.KEY_F11;
            case Keyboard.KEY_F12 -> EvdevKeys.KEY_F12;
            case Keyboard.KEY_F13 -> EvdevKeys.KEY_F13;
            case Keyboard.KEY_F14 -> EvdevKeys.KEY_F14;
            case Keyboard.KEY_F15 -> EvdevKeys.KEY_F15;
            case Keyboard.KEY_F16 -> EvdevKeys.KEY_F16;
            case Keyboard.KEY_F17 -> EvdevKeys.KEY_F17;
            case Keyboard.KEY_F18 -> EvdevKeys.KEY_F18;
            case Keyboard.KEY_F19 -> EvdevKeys.KEY_F19;
            case Keyboard.KEY_NUMPADENTER -> EvdevKeys.KEY_KPENTER;
            case Keyboard.KEY_RCONTROL -> EvdevKeys.KEY_RIGHTCTRL;
            case Keyboard.KEY_DIVIDE -> EvdevKeys.KEY_KPSLASH;
            case Keyboard.KEY_RMENU -> EvdevKeys.KEY_RIGHTALT;
            case Keyboard.KEY_HOME -> EvdevKeys.KEY_HOME;
            case Keyboard.KEY_UP -> EvdevKeys.KEY_UP;
            case Keyboard.KEY_PRIOR -> EvdevKeys.KEY_PAGEUP;
            case Keyboard.KEY_LEFT -> EvdevKeys.KEY_LEFT;
            case Keyboard.KEY_RIGHT -> EvdevKeys.KEY_RIGHT;
            case Keyboard.KEY_END -> EvdevKeys.KEY_END;
            case Keyboard.KEY_DOWN -> EvdevKeys.KEY_DOWN;
            case Keyboard.KEY_NEXT -> EvdevKeys.KEY_PAGEDOWN;
            case Keyboard.KEY_INSERT -> EvdevKeys.KEY_INSERT;
            case Keyboard.KEY_DELETE -> EvdevKeys.KEY_DELETE;
            case Keyboard.KEY_NUMPADEQUALS -> EvdevKeys.KEY_KPEQUAL;
            case Keyboard.KEY_PAUSE -> EvdevKeys.KEY_PAUSE;
            default -> 0;
        };
    }
}
