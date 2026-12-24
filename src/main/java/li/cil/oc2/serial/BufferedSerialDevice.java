/* SPDX-License-Identifier: MIT */

package li.cil.oc2.serial;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.bytes.ByteArrayFIFOQueue;
import it.unimi.dsi.fastutil.shorts.ShortArrayFIFOQueue;
import li.cil.ceres.Ceres;
import li.cil.ceres.api.Serialized;
import li.cil.sedna.Sedna;
import li.cil.sedna.api.Interrupt;
import li.cil.sedna.api.device.InterruptSource;
import li.cil.sedna.api.device.MemoryMappedDevice;
import li.cil.sedna.api.device.Resettable;
import li.cil.sedna.api.device.Steppable;
import li.cil.sedna.api.device.bus.DeviceClass;
import li.cil.sedna.api.device.bus.DeviceDescription;
import li.cil.sedna.api.device.bus.DeviceDescriptionProvider;
import li.cil.sedna.device.bus.DeviceDescriptionRegistry;
import li.cil.sedna.device.bus.DevicePortRegistry;
import li.cil.sedna.device.serial.UART16550A;
import li.cil.sedna.devicetree.DeviceTreeRegistry;
import li.cil.sedna.devicetree.provider.UART16550AProvider;

@Serialized
public final class BufferedSerialDevice implements MemoryMappedDevice, Steppable, Resettable, InterruptSource {

    public static final int PORT_COUNT = 8;
    public static final int FRAME_ERROR_FLAG = 0x100;

    private static final int RX_BACKLOG_TICKS = 2;
    private static final int TX_BACKLOG_TICKS = 2;
    private static boolean initialized;

    static synchronized void initialize() {
        if (initialized) return;
        Sedna.initialize();
        DeviceDescriptionRegistry.putProvider(
            BufferedSerialDevice.class,
            DeviceDescriptionProvider.of(new DeviceDescription(DeviceClass.CHARACTER, "UART")));
        DevicePortRegistry.putWidth(BufferedSerialDevice.class, PORT_COUNT);
        DeviceTreeRegistry.putProvider(BufferedSerialDevice.class, new UART16550AProvider());
        Ceres.putSerializer(ShortArrayFIFOQueue.class, new ShortArrayFIFOQueueSerializer());
        initialized = true;
    }

    private final UART16550A uart = new UART16550A();

    private final transient Object lock = new Object();
    private final ShortArrayFIFOQueue rxQueue = new ShortArrayFIFOQueue(256);
    private final ByteArrayFIFOQueue txQueue = new ByteArrayFIFOQueue(256);

    public Interrupt getInterrupt() {
        return uart.getInterrupt();
    }

    public int getBaudDivisor() {
        return uart.getBaudDivisor();
    }

    public int getBaudRate() {
        return uart.getBaudRate();
    }

    public void setBaudRate(final int value) {
        uart.setBaudRate(value);
    }

    // --------------------------------------------------------------------- //
    // For direct interaction, e.g. terminal block stepped on server tick

    boolean enqueueInput(byte[] values, int limit) {
        synchronized (lock) {
            if (values.length > limit - txQueue.size()) return false;
            for (byte value : values) txQueue.enqueue(value);
            return true;
        }
    }

    // A scripted peripheral, unlike a keyboard paste, reports how much of a write was accepted.
    int offerInput(byte[] values, int inFlight, boolean utf8) {
        synchronized (lock) {
            int count = Math.min(values.length, Math.max(0, backlogCapacity() - txQueue.size() - inFlight));
            if (utf8 && count < values.length) {
                while (count > 0 && (values[count] & 0xC0) == 0x80) --count;
            }
            for (int i = 0; i < count; ++i) txQueue.enqueue(values[i]);
            return count;
        }
    }

    void prependInput(byte[] values) {
        synchronized (lock) {
            for (int i = values.length - 1; i >= 0; --i) txQueue.enqueueFirst(values[i]);
        }
    }

    byte[] pendingInput() {
        synchronized (lock) {
            byte[] copy = new byte[txQueue.size()];
            for (int i = 0; i < copy.length; i++) {
                copy[i] = txQueue.dequeueByte();
                txQueue.enqueue(copy[i]);
            }
            return copy;
        }
    }

    byte[] pendingDisplay(byte errorChar) {
        synchronized (lock) {
            byte[] copy = new byte[rxQueue.size()];
            for (int i = 0; i < copy.length; i++) {
                short value = rxQueue.dequeueShort();
                rxQueue.enqueue(value);
                copy[i] = (value & FRAME_ERROR_FLAG) != 0 ? errorChar : (byte) value;
            }
            return copy;
        }
    }

    public int receive() {
        synchronized (lock) {
            return rxQueue.isEmpty() ? -1 : rxQueue.dequeueShort() & 0xFFFF;
        }
    }

    // --------------------------------------------------------------------- //
    // For indirect interaction, e.g. serial card stepped on worker thread

    public int offer(final byte[] values, final boolean garbled) {
        synchronized (lock) {
            final int count = Math.min(
                values.length,
                Math.max(0, RX_BACKLOG_TICKS * SerialLine.bytesPerTick(uart.getBaudRate()) - rxQueue.size()));
            final int flag = garbled ? FRAME_ERROR_FLAG : 0;
            for (int i = 0; i < count; i++) {
                rxQueue.enqueue((short) ((values[i] & 0xFF) | flag));
            }
            return count;
        }
    }

    @Nullable
    public byte[] poll(final int count) {
        synchronized (lock) {
            final int available = Math.min(count, txQueue.size());
            if (available <= 0) {
                return null;
            }

            final byte[] result = new byte[available];
            for (int i = 0; i < available; i++) {
                result[i] = txQueue.dequeueByte();
            }
            return result;
        }
    }

    @Override
    public void step(final int cycles) {
        synchronized (lock) {
            while (!rxQueue.isEmpty() && uart.canPutByte()) {
                final int value = rxQueue.dequeueShort() & 0xFFFF;
                if ((value & FRAME_ERROR_FLAG) != 0) {
                    uart.putFrameError((byte) value);
                } else {
                    uart.putByte((byte) value);
                }
            }

            int value;
            while (txQueue.size() < backlogCapacity() && (value = uart.read()) >= 0) {
                txQueue.enqueue((byte) value);
            }
        }

        uart.step(cycles);
    }

    @Override
    public void reset() {
        synchronized (lock) {
            rxQueue.clear();
            txQueue.clear();
        }

        uart.reset();
    }

    @Override
    public Iterable<Interrupt> getInterrupts() {
        return uart.getInterrupts();
    }

    @Override
    public int getLength() {
        return uart.getLength();
    }

    @Override
    public int getSupportedSizes() {
        return uart.getSupportedSizes();
    }

    @Override
    public long load(final int offset, final int sizeLog2) {
        return uart.load(offset, sizeLog2);
    }

    @Override
    public void store(final int offset, final long value, final int sizeLog2) {
        uart.store(offset, value, sizeLog2);
    }

    private int backlogCapacity() {
        return Math.max(1, TX_BACKLOG_TICKS * uart.getBaudRate() / (20 * SerialLine.BITS_PER_BYTE));
    }
}
