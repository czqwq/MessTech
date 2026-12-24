/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.computercraft;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import li.cil.oc2.serial.BufferedSerialDevice;
import li.cil.oc2.serial.SerialFrame;
import li.cil.oc2.serial.SerialPort;

/** The OC2 serial peripheral protocol, independent of the installed ComputerCraft API classes. */
final class SerialPeripheral {

    static final String TYPE = "oc2_serial_interface";
    static final String DATA_EVENT = "oc2_serial_data";
    private static final String[] METHODS = { "write", "read", "available", "clear", "getBaudRate", "setBaudRate",
        "getAddress", "setAddress", "getOverrunCount", "getRxErrorCount", "getTxErrorCount", "getNoiseCount" };
    private static final Object[] NONE = new Object[0];
    // At most two ticks can be queued, each of which is bounded by an OC2 frame. Limit copies on the Lua thread.
    private static final int MAX_WRITE = SerialFrame.MAX_DATA_SIZE * 2;

    final SerialPort port = new SerialPort();

    String[] methods() {
        return METHODS.clone();
    }

    Object[] call(int index, Object[] arguments) {
        if (index < 0 || index >= METHODS.length) throw new IllegalArgumentException("Invalid serial method");
        Object first = arguments == null || arguments.length == 0 ? null : arguments[0];
        switch (METHODS[index]) {
            case "write":
                byte[] bytes = toBytes(first);
                return new Object[] { first instanceof String ? port.writeText(bytes) : port.write(bytes) };
            case "read":
                int count = first == null ? Integer.MAX_VALUE : integer(first, Integer.MIN_VALUE, Integer.MAX_VALUE);
                boolean binary = arguments != null && arguments.length > 1 && Boolean.TRUE.equals(arguments[1]);
                return read(count, binary);
            case "available":
                return new Object[] { port.available() };
            case "clear":
                port.clear();
                return NONE;
            case "getBaudRate":
                return new Object[] { port.getBaudRate() };
            case "setBaudRate":
                port.setBaudRate(integer(first, SerialPort.MIN_BAUD_RATE, SerialPort.MAX_BAUD_RATE));
                return NONE;
            case "getAddress":
                return new Object[] { port.getAddress() };
            case "setAddress":
                port.setAddress(integer(first, 0, SerialFrame.MAX_ADDRESS));
                return NONE;
            case "getOverrunCount":
                return new Object[] { port.getOverrunCount() };
            case "getRxErrorCount":
                return new Object[] { port.getRxErrorCount() };
            case "getTxErrorCount":
                return new Object[] { port.getTxErrorCount() };
            case "getNoiseCount":
                return new Object[] { port.getNoiseCount() };
            default:
                throw new IllegalArgumentException("Invalid serial method");
        }
    }

    private static int integer(Object argument, int min, int max) {
        if (argument instanceof Number number) {
            double value = number.doubleValue();
            if (value >= min && value <= max && value == Math.rint(value)) return (int) value;
        }
        throw new IllegalArgumentException("Expected an integer in [" + min + ", " + max + "]");
    }

    // CC 1.75 converts all Lua strings via Java String, so also accept one-based tables for arbitrary binary data.
    private static byte[] toBytes(Object argument) {
        if (argument instanceof String text) {
            return text.substring(0, Math.min(text.length(), MAX_WRITE))
                .getBytes(StandardCharsets.UTF_8);
        }
        if (argument instanceof Map<?, ?>values) {
            byte[] data = new byte[Math.min(values.size(), MAX_WRITE)];
            for (int i = 0; i < data.length; ++i) {
                Object value = values.get((double) (i + 1));
                if (value == null) value = values.get(i + 1);
                data[i] = (byte) integer(value, 0, 255);
            }
            return data;
        }
        throw new IllegalArgumentException("Expected a string or byte table");
    }

    private Object[] read(int count, boolean binary) {
        short[] values = binary ? port.read(count) : port.readText(count);
        if (values.length == 0) return NONE;
        int noiseCount = 0;
        byte[] data = new byte[values.length];
        for (int i = 0; i < values.length; ++i) {
            data[i] = (byte) values[i];
            if ((values[i] & BufferedSerialDevice.FRAME_ERROR_FLAG) != 0) ++noiseCount;
        }
        if (!binary) return new Object[] { new String(data, StandardCharsets.UTF_8), noiseCount };
        Map<Integer, Integer> bytes = new LinkedHashMap<>();
        for (int i = 0; i < data.length; ++i) bytes.put(i + 1, data[i] & 0xFF);
        return new Object[] { bytes, noiseCount };
    }
}
