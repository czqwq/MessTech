/* SPDX-License-Identifier: MIT */

package li.cil.oc2.serial;

import java.util.Arrays;

import net.minecraft.nbt.NBTTagCompound;

import it.unimi.dsi.fastutil.shorts.ShortArrayFIFOQueue;

/**
 * One serial socket exposed to an external computer. The Lua thread only accesses synchronized
 * queues and configuration. Advancing the line and interacting with the world belongs to the server.
 */
public final class SerialPort {

    public static final int MIN_BAUD_RATE = SerialEndpoint.MIN_BAUD_RATE;
    public static final int MAX_BAUD_RATE = SerialEndpoint.MAX_BAUD_RATE;
    private static final int RECEIVE_BACKLOG_TICKS = 10;

    private final SerialEndpoint endpoint = new SerialEndpoint();
    private final ShortArrayFIFOQueue received = new ShortArrayFIFOQueue();
    private int overruns;
    private boolean changed;
    private Runnable listener;

    public synchronized int getAddress() {
        return endpoint.address();
    }

    public synchronized int getBaudRate() {
        return endpoint.baudRate();
    }

    public synchronized void setAddress(int address) {
        changed |= endpoint.configure(address, endpoint.baudRate());
    }

    public synchronized void setBaudRate(int baudRate) {
        changed |= endpoint.configure(endpoint.address(), baudRate);
    }

    public synchronized void loadConfiguration(NBTTagCompound tag) {
        boolean stored = tag.hasKey("address", 3) && tag.hasKey("baudRate", 3);
        if (stored) {
            endpoint.configure(tag.getInteger("address"), tag.getInteger("baudRate"));
        }
        // Persist a new or repaired random address on the next server tick.
        changed = !stored || tag.getInteger("address") != endpoint.address()
            || tag.getInteger("baudRate") != endpoint.baudRate();
    }

    public synchronized NBTTagCompound takeChangedConfiguration() {
        if (!changed) return null;
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("address", endpoint.address());
        tag.setInteger("baudRate", endpoint.baudRate());
        changed = false;
        return tag;
    }

    public synchronized int getOverrunCount() {
        return endpoint.line()
            .getOverrunCount() + overruns;
    }

    public synchronized int getRxErrorCount() {
        return endpoint.line()
            .getRxErrorCount();
    }

    public synchronized int getTxErrorCount() {
        return endpoint.line()
            .getTxErrorCount();
    }

    public synchronized int getNoiseCount() {
        return endpoint.line()
            .getNoiseCount();
    }

    public synchronized int available() {
        return received.size();
    }

    public synchronized short[] read(int count) {
        short[] result = new short[Math.max(0, Math.min(count, received.size()))];
        for (int i = 0; i < result.length; ++i) result[i] = received.dequeueShort();
        return result;
    }

    /** Keep a partial UTF-8 character for the next text read, including when a frame ends mid-character. */
    public synchronized short[] readText(int count) {
        short[] result = read(count);
        for (int i = result.length - 1; i >= Math.max(0, result.length - 3); --i) {
            int value = result[i];
            if ((value & BufferedSerialDevice.FRAME_ERROR_FLAG) != 0) break;
            if ((value & 0xC0) == 0x80) continue;
            if (value < 0xC2 || value > 0xF4) break;
            int length = value < 0xE0 ? 2 : value < 0xF0 ? 3 : 4;
            if (i + length <= result.length) break;
            for (int j = result.length - 1; j >= i; --j) received.enqueueFirst(result[j]);
            return Arrays.copyOf(result, i);
        }
        return result;
    }

    public synchronized int write(byte[] values) {
        return endpoint.write(values, false);
    }

    public synchronized int writeText(byte[] values) {
        return endpoint.write(values, true);
    }

    public synchronized void clear() {
        received.clear();
    }

    public synchronized void setListener(Runnable listener) {
        this.listener = listener;
    }

    public synchronized void receive(long tick, byte[] frame) {
        endpoint.receive(tick, frame);
    }

    public byte[] transmit(long tick) {
        byte[] frame;
        Runnable notify = null;
        synchronized (this) {
            frame = endpoint.transmit(tick);
            int capacity = Math
                .max(SerialFrame.MAX_DATA_SIZE, RECEIVE_BACKLOG_TICKS * SerialLine.bytesPerTick(endpoint.baudRate()));
            int value;
            while ((value = endpoint.receiveValue()) >= 0) {
                if (received.size() < capacity) {
                    received.enqueue((short) value);
                    notify = listener;
                } else {
                    ++overruns;
                }
            }
        }
        // Never hold the port lock while a mod queues an event on its own computer thread.
        if (notify != null) notify.run();
        return frame;
    }
}
