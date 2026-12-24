/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.gui;

import java.util.Arrays;

import li.cil.oc2.serial.SerialFrame;

/** Keep the initial rate in the picker even for non-preset rates configured by a different client. */
final class TerminalSettings {

    private static final int[] PRESETS = { 300, 1200, 2400, 4800, 9600, 19200, 38400, 57600, 115200 };

    private final int originalAddress;
    private final int originalRate;
    private final int[] rates;
    private int index;

    TerminalSettings(int address, int baudRate) {
        originalAddress = address;
        originalRate = baudRate;
        int match = Arrays.binarySearch(PRESETS, baudRate);
        if (match >= 0) {
            rates = PRESETS;
            index = match;
        } else {
            rates = Arrays.copyOf(PRESETS, PRESETS.length + 1);
            index = -1 - match;
            System.arraycopy(PRESETS, index, rates, index + 1, PRESETS.length - index);
            rates[index] = baudRate;
        }
    }

    void cycle(int direction) {
        index = Math.floorMod(index + direction, rates.length);
    }

    int baudRate() {
        return rates[index];
    }

    // Apply only edited fields if another player changed the endpoint while this view was open.
    int baudRate(int currentValue) {
        return baudRate() == originalRate ? currentValue : baudRate();
    }

    int address(String text, int currentValue) {
        if (text.isEmpty() || text.length() > 3) return -1;
        int address = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') return -1;
            address = address * 10 + c - '0';
        }
        if (address > SerialFrame.MAX_ADDRESS) return -1;
        return address == originalAddress ? currentValue : address;
    }
}
