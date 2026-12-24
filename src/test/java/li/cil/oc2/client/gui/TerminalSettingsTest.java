/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.gui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TerminalSettingsTest {

    @Test
    public void pickerPreservesCustomRatesAndWraps() {
        TerminalSettings settings = new TerminalSettings(1, 14400);
        assertEquals(14400, settings.baudRate());
        settings.cycle(-1);
        assertEquals(9600, settings.baudRate());
        settings.cycle(1);
        assertEquals(14400, settings.baudRate());
        settings.cycle(1);
        assertEquals(19200, settings.baudRate());
        settings = new TerminalSettings(1, 115200);
        settings.cycle(1);
        assertEquals(300, settings.baudRate());
        settings.cycle(-1);
        assertEquals(115200, settings.baudRate());
    }

    @Test
    public void rejectsMalformedAndBroadcastAddresses() {
        TerminalSettings settings = new TerminalSettings(1, 9600);
        assertEquals(0, settings.address("0", 1));
        assertEquals(254, settings.address("254", 1));
        for (String invalid : new String[] { "", "255", "999", "-1", "+1", "0010", "1a", " 1", "２" }) {
            assertEquals(invalid, -1, settings.address(invalid, 1));
        }
    }

    @Test
    public void uneditedFieldsFollowOtherPlayersChanges() {
        TerminalSettings settings = new TerminalSettings(1, 14400);
        assertEquals(25, settings.address("001", 25));
        assertEquals(2, settings.address("2", 25));
        assertEquals(57600, settings.baudRate(57600));
        settings.cycle(1);
        assertEquals(19200, settings.baudRate(57600));
        settings.cycle(-1);
        assertEquals(57600, settings.baudRate(57600));
    }
}
