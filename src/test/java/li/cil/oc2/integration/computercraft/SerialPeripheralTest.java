/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.computercraft;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Before;
import org.junit.Test;

import li.cil.oc2.serial.SerialFrame;
import li.cil.oc2.serial.SerialPort;

public final class SerialPeripheralTest {

    private final SerialPeripheral first = new SerialPeripheral();
    private final SerialPeripheral second = new SerialPeripheral();
    private long tick = 1;

    @Before
    public void connect() {
        call(first, "setAddress", 1.0);
        call(second, "setAddress", 2.0);
    }

    @Test
    public void upstreamMethodsAndEvents() {
        AtomicInteger notifications = new AtomicInteger();
        second.port.setListener(notifications::incrementAndGet);
        assertEquals(12, first.methods().length);
        assertEquals("oc2_serial_interface", SerialPeripheral.TYPE);
        assertEquals("oc2_serial_data", SerialPeripheral.DATA_EVENT);
        assertEquals(9600, call(first, "getBaudRate")[0]);
        assertEquals(4, call(first, "write", "ping")[0]);
        advance(4);
        assertEquals(1, notifications.get());
        assertEquals(0, call(first, "available")[0]);
        assertEquals(4, call(second, "available")[0]);
        assertArrayEquals(new Object[] { "pi", 0 }, call(second, "read", 2));
        assertArrayEquals(new Object[] { "ng", 0 }, call(second, "read"));
        assertEquals(0, call(second, "read").length);
        assertEquals(0, call(second, "getOverrunCount")[0]);
    }

    @Test
    public void binaryTablesPreserveAllValuesAndPartialWrites() {
        int written = 0;
        while (written < 256) {
            Map<Double, Double> bytes = new LinkedHashMap<>();
            for (int i = written; i < 256; ++i) bytes.put((double) (i - written + 1), (double) i);
            int count = (int) call(first, "write", bytes)[0];
            assertTrue(count > 0 && count <= 96);
            written += count;
            advance(1);
        }
        advance(4);
        Object[] result = call(second, "read", 256, true);
        Map<?, ?> received = (Map<?, ?>) result[0];
        assertEquals(256, received.size());
        for (int i = 0; i < 256; ++i) assertEquals(i, received.get(i + 1));
        assertEquals(0, result[1]);
    }

    @Test
    public void textSplitAcrossFramesAndQueueLimitsKeepsWholeCharacters() {
        String prefix = "A".repeat(47);
        assertEquals(50, call(first, "write", prefix + "测")[0]);
        advance(2);
        assertArrayEquals(new Object[] { prefix, 0 }, call(second, "read"));
        assertEquals(1, call(second, "available")[0]);
        advance(1);
        assertEquals(0, call(second, "read", 1).length);
        assertArrayEquals(new Object[] { "测", 0 }, call(second, "read"));
        assertEquals(95, call(first, "write", "x".repeat(95) + "试")[0]);
        advance(3);
        assertEquals(3, call(first, "write", "试")[0]);
        advance(2);
        assertArrayEquals(new Object[] { "x".repeat(95) + "试", 0 }, call(second, "read"));
    }

    @Test
    public void mismatchedBaudAndContendingWritersReportFrameErrors() {
        call(second, "setBaudRate", 19200);
        call(first, "write", "hello");
        advance(3);
        int count = (int) call(second, "available")[0];
        assertTrue(count > 0);
        assertEquals(count, call(second, "read")[1]);
        assertEquals(1, call(second, "getNoiseCount")[0]);
        call(second, "setBaudRate", 9600);
        call(first, "write", "A".repeat(48));
        call(second, "write", "B".repeat(48));
        advance(3);
        assertEquals(1, call(second, "getTxErrorCount")[0]);
        assertEquals(1, call(second, "getRxErrorCount")[0]);
        assertEquals(1, call(first, "getRxErrorCount")[0]);
    }

    @Test
    public void slowReaderGetsBoundedBacklogAndExplicitOverflow() {
        for (int i = 0; i < 25; ++i) {
            assertEquals(48, call(first, "write", "x".repeat(48))[0]);
            advance(1);
        }
        advance(2);
        assertEquals(SerialFrame.MAX_DATA_SIZE, call(second, "available")[0]);
        assertEquals(25 * 48 - SerialFrame.MAX_DATA_SIZE, call(second, "getOverrunCount")[0]);
        call(second, "clear");
        assertEquals(0, call(second, "available")[0]);
    }

    @Test
    public void baseConfigurationRestoresWithoutLeakingDataAcrossLoads() {
        call(first, "setAddress", 254.0);
        call(first, "setBaudRate", 115200.0);
        call(first, "write", "not sent");
        NBTTagCompound saved = first.port.takeChangedConfiguration();
        assertNull(first.port.takeChangedConfiguration());
        SerialPort restored = new SerialPort();
        restored.loadConfiguration(saved);
        assertEquals(254, restored.getAddress());
        assertEquals(115200, restored.getBaudRate());
        assertNull(restored.transmit(1));
        assertEquals(0, restored.available());
    }

    @Test
    public void invalidLuaArgumentsCannotPartiallyWriteOrChangeSettings() {
        assertThrows(IllegalArgumentException.class, () -> call(first, "setAddress", -1.0));
        assertThrows(IllegalArgumentException.class, () -> call(first, "setAddress", 255.0));
        assertThrows(IllegalArgumentException.class, () -> call(first, "setAddress", 1.5));
        assertThrows(IllegalArgumentException.class, () -> call(first, "setBaudRate", 299.0));
        assertThrows(IllegalArgumentException.class, () -> call(first, "setBaudRate", Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> call(first, "setBaudRate", 115201.0));
        assertThrows(IllegalArgumentException.class, () -> call(first, "write", Map.of(1, 0, 3, 5)));
        assertThrows(IllegalArgumentException.class, () -> call(first, "write", Map.of(1, 0, 2, 256)));
        assertEquals(1, call(first, "getAddress")[0]);
        assertEquals(9600, call(first, "getBaudRate")[0]);
        assertNull(first.port.transmit(1));
    }

    @Test
    public void sharedAddressSuppressesEchoAndSameTickCannotSendAgain() {
        call(first, "setAddress", 2);
        call(first, "write", "hello");
        advance(1);
        assertNull(first.port.transmit(tick - 1));
        advance(3);
        assertEquals(0, call(second, "available")[0]);
    }

    private Object[] call(SerialPeripheral peripheral, String name, Object... args) {
        return peripheral.call(
            Arrays.asList(peripheral.methods())
                .indexOf(name),
            args);
    }

    private void advance(int count) {
        for (int i = 0; i < count; ++i, ++tick) {
            byte[] fromFirst = first.port.transmit(tick);
            if (fromFirst != null) second.port.receive(tick, fromFirst);
            byte[] fromSecond = second.port.transmit(tick);
            if (fromSecond != null) first.port.receive(tick, fromSecond);
        }
    }
}
