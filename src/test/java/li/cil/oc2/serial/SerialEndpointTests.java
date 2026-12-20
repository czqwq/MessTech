/* SPDX-License-Identifier: MIT */

package li.cil.oc2.serial;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.Test;

import li.cil.sedna.device.bus.DeviceDescriptionRegistry;
import li.cil.sedna.device.bus.DevicePortRegistry;
import li.cil.sedna.devicetree.DeviceTreeRegistry;
import li.cil.sedna.z80.Z80Board;

public final class SerialEndpointTests {

    @Test
    public void cardAppearsInBothHardwareDiscoveryMechanisms() {
        BufferedSerialDevice.initialize();
        BufferedSerialDevice device = new BufferedSerialDevice();
        assertEquals(
            "uart",
            DeviceTreeRegistry.getProvider(device)
                .getName(device)
                .orElse(""));
        assertEquals(
            "UART",
            DeviceDescriptionRegistry.getDescriptions(device)
                .get(0)
                .name());
        assertEquals(
            8,
            DevicePortRegistry.getWidth(device)
                .orElse(-1));
        assertTrue(
            new Z80Board().addPortDevice(device)
                .isPresent());
    }

    @Test
    public void consolePromptAndKeyboardCrossAnActualUart() {
        BufferedSerialDevice card = new BufferedSerialDevice();
        Uart.enableFifo(card);
        long[] time = { 10 };
        SerialLine line = new SerialLine(card, () -> time[0], SerialFrame.macOf(15));
        SerialEndpoint terminal = endpoint(14);
        byte[] prompt = bytes("/ # ");
        for (byte value : prompt) {
            Uart.write(card, value);
            card.step(1);
        }
        terminal.receive(10, line.frameForTick());
        assertNull(terminal.transmit(10));
        assertEquals(0, terminal.output().length);
        terminal.transmit(11);
        assertArrayEquals(prompt, terminal.output());
        terminal.input(bytes("ls\r"));
        time[0] = 12;
        line.writeEthernetFrame(terminal.transmit(12));
        time[0]++;
        line.currentTick();
        assertEquals("ls\r", Uart.drain(card));
    }

    @Test
    public void pasteIsLimitedAtTheLineAndNotDuplicatedWithinATick() {
        SerialEndpoint endpoint = endpoint(42);
        byte[] payload = new byte[96];
        Arrays.fill(payload, (byte) 'a');
        assertTrue(endpoint.input(payload));
        assertEquals(
            48,
            SerialFrame.fromEthernetFrame(endpoint.transmit(1))
                .data().length);
        assertNull(endpoint.transmit(1));
        assertEquals(
            48,
            SerialFrame.fromEthernetFrame(endpoint.transmit(2))
                .data().length);
        assertNull(endpoint.transmit(3));
    }

    @Test
    public void aPendingBurstAndKeyboardInputSurviveReloadExactlyOnce() {
        SerialEndpoint terminal = endpoint(12);
        terminal.receive(1, new SerialFrame(SerialFrame.macOf(13), 12, bytes("hello")).toEthernetFrame());
        terminal.input(bytes("world"));
        SerialEndpoint restored = endpoint(12);
        restored.restore(terminal.pendingInput(), terminal.pendingOutput());
        assertArrayEquals(bytes("hello"), restored.output());
        assertEquals(0, restored.output().length);
        assertArrayEquals(
            bytes("world"),
            SerialFrame.fromEthernetFrame(restored.transmit(2))
                .data());
        assertNull(restored.transmit(3));
    }

    @Test
    public void ratesMustMatchAndAStationIgnoresItsOwnTraffic() {
        SerialEndpoint terminal = endpoint(1);
        terminal.receive(1, new SerialFrame(SerialFrame.macOf(1), 12, bytes("self")).toEthernetFrame());
        terminal.transmit(2);
        assertEquals(0, terminal.output().length);
        terminal.receive(2, new SerialFrame(SerialFrame.macOf(2), 6, bytes("abcdef")).toEthernetFrame());
        terminal.transmit(3);
        assertArrayEquals(bytes("~~~"), terminal.output());
        assertTrue(terminal.frameError());
    }

    @Test
    public void invalidConfigurationsAndOversizedBuffersAreRejected() {
        SerialEndpoint terminal = endpoint(0);
        assertFalse(terminal.configure(-1, 9600));
        assertFalse(terminal.configure(255, 9600));
        assertFalse(terminal.configure(7, 0));
        assertFalse(terminal.configure(7, 115201));
        assertEquals(0, terminal.address());
        assertEquals(9600, terminal.baudRate());
        assertTrue(terminal.configure(254, 300));
        assertTrue(terminal.configure(0, 115200));
        assertFalse(terminal.input(new byte[65536]));
        terminal.restore(new byte[65536], new byte[65536]);
        assertNull(terminal.transmit(1));
        assertEquals(0, terminal.output().length);
    }

    private static SerialEndpoint endpoint(int address) {
        SerialEndpoint endpoint = new SerialEndpoint();
        endpoint.configure(address, 9600);
        return endpoint;
    }

    private static byte[] bytes(String data) {
        return data.getBytes(StandardCharsets.UTF_8);
    }
}
