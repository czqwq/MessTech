/* SPDX-License-Identifier: MIT */

package li.cil.oc2.serial;

import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;

import javax.annotation.Nullable;

import li.cil.ceres.api.Serialized;

// Simulates serial behavior to some degree. In no way "realistic", but close enough for our
// purposes for now. Data accumulates for a full tick so we can use that window to determine
// whether the data written could theoretically have fit inside our baud rate. If this interface
// sent something in such an overloaded tick will then be flagged for a tx error as well.
@Serialized
@SuppressWarnings("NonAtomicOperationOnVolatileField") // We don't have competing writes to the volatile fields.
public final class SerialLine {

    static final int BITS_PER_BYTE = 10; // start bit, eight data bits, stop bit.
    private static final byte[] EMPTY = new byte[0];

    private final transient BufferedSerialDevice port;
    private final transient LongSupplier gameTime;
    private final transient byte[] sourceMac;

    // The following block of fields is valid only for the current tick.
    private long currentTick = Long.MIN_VALUE;
    private int divisor;
    private int bytesPerTick;
    private int txBits;
    private int txBytes;
    private int rxBytes;
    private int rxSampledBytes;
    private boolean hasNoise;
    private byte[] rxData = EMPTY;

    private volatile int overrunCount;
    private volatile int rxErrorCount;
    private volatile int txErrorCount;
    private volatile int noiseCount;

    @Nullable
    private transient byte[] frameThisTick;

    public SerialLine(final BufferedSerialDevice port, final LongSupplier gameTime, final byte[] sourceMac) {
        this.port = port;
        this.gameTime = gameTime;
        this.sourceMac = sourceMac;
    }

    public int getOverrunCount() {
        return overrunCount;
    }

    public int getRxErrorCount() {
        return rxErrorCount;
    }

    public int getTxErrorCount() {
        return txErrorCount;
    }

    public int getNoiseCount() {
        return noiseCount;
    }

    // Receiving a peer's frame can advance the line before this terminal's own tile tick. In that case
    // transmit() has already dequeued the bytes, but the cached frame has not yet gone onto the wire.
    int unsentLength(long lastSentTick) {
        return currentTick != lastSentTick && frameThisTick != null ? txBytes : 0;
    }

    byte[] unsentData(long lastSentTick) {
        if (unsentLength(lastSentTick) == 0) return EMPTY;
        SerialFrame frame = SerialFrame.fromEthernetFrame(frameThisTick);
        return frame == null ? EMPTY : frame.data();
    }

    void finish(long lastSentTick) {
        port.prependInput(unsentData(lastSentTick));
        deliverReceived();
    }

    // A reconfiguration can replace a line between this tick's send and its last incoming frame.
    // The replacement still samples received data, but cannot reserve a second burst for that tick.
    void startAfterTransmit(long tick) {
        currentTick = tick;
        divisor = port.getBaudDivisor();
        bytesPerTick = bytesPerTick(port.getBaudRate());
        txBits = BITS_PER_BYTE - 1;
    }

    /** Save only the still-undelivered burst for an external terminal. No guest-controlled object graph in tile NBT. */
    byte[] pendingDisplay(byte errorChar) {
        if (rxBytes == 0) return EMPTY;
        if (!hasNoise && txBytes + rxBytes <= bytesPerTick) return rxData.clone();
        byte[] noisy = new byte[Math.min(rxSampledBytes, bytesPerTick)];
        Arrays.fill(noisy, errorChar);
        return noisy;
    }

    public long currentTick() {
        advance();
        return currentTick;
    }

    @Nullable
    public byte[] frameForTick() {
        advance();
        return frameThisTick;
    }

    public void writeEthernetFrame(final byte[] ethernetFrame) {
        accept(ethernetFrame);
    }

    boolean accept(final byte[] ethernetFrame) {
        final SerialFrame frame = SerialFrame.fromEthernetFrame(ethernetFrame);
        if (frame == null || Arrays.equals(frame.sourceMac(), sourceMac)) {
            return false;
        }

        advance();

        final byte[] data = frame.data();
        rxBytes = Math.min(SerialFrame.MAX_DATA_SIZE + 1, rxBytes + data.length);

        final int sampled;
        if (frame.baudDivisor() != divisor) {
            hasNoise = true;
            sampled = (int) Math.min(
                SerialFrame.MAX_DATA_SIZE,
                Math.max(1L, (long) data.length * Math.max(1, frame.baudDivisor()) / Math.max(1, divisor)));
        } else {
            sampled = data.length;
            if (txBytes + rxBytes <= bytesPerTick) {
                final int offset = rxData.length;
                rxData = Arrays.copyOf(rxData, offset + data.length);
                System.arraycopy(data, 0, rxData, offset, data.length);
            }
        }
        rxSampledBytes = Math.min(rxSampledBytes + sampled, SerialFrame.MAX_DATA_SIZE);
        return true;
    }

    static int bytesPerTick(final int baudRate) {
        return (baudRate / 20 + BITS_PER_BYTE - 1) / BITS_PER_BYTE; // what one tick's bucket sends
    }

    private void advance() {
        final long tick = gameTime.getAsLong();
        if (tick == currentTick) {
            return;
        }

        deliverReceived();

        final int baudRate = port.getBaudRate();
        divisor = port.getBaudDivisor();
        bytesPerTick = bytesPerTick(baudRate);

        final int bitsPerTick = baudRate / 20;
        final int ceiling = bitsPerTick + BITS_PER_BYTE - 1; // one tick's worth, plus what is left of a byte
        if (currentTick == Long.MIN_VALUE || tick - currentTick > 1) {
            txBits = ceiling;
        } else {
            txBits = Math.min(txBits + bitsPerTick, ceiling);
        }

        currentTick = tick;

        frameThisTick = transmit();
    }

    @Nullable
    private byte[] transmit() {
        final int count = Math.min(txBits / BITS_PER_BYTE, SerialFrame.MAX_DATA_SIZE);
        if (count <= 0) {
            return null;
        }

        final byte[] data = port.poll(count);
        if (data == null) {
            return null;
        }
        txBits -= data.length * BITS_PER_BYTE;
        txBytes += data.length;

        return new SerialFrame(sourceMac, divisor, data).toEthernetFrame();
    }

    private void deliverReceived() {
        if (rxBytes > 0) {
            if (hasNoise || txBytes + rxBytes > bytesPerTick) {
                if (hasNoise) {
                    noiseCount++;
                } else {
                    rxErrorCount++;
                }
                if (txBytes > 0) {
                    txErrorCount++;
                }
                offerNoise(rxSampledBytes);
            } else {
                overrunCount += rxData.length - port.offer(rxData, false);
            }
        }

        txBytes = 0;
        rxBytes = 0;
        rxSampledBytes = 0;
        hasNoise = false;
        rxData = EMPTY;
    }

    private void offerNoise(final int length) {
        final byte[] noise = new byte[Math.min(length, bytesPerTick)];
        ThreadLocalRandom.current()
            .nextBytes(noise);
        overrunCount += noise.length - port.offer(noise, true);
    }
}
