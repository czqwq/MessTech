/* SPDX-License-Identifier: MIT */

package li.cil.oc2.serial;

import java.util.Arrays;

/** Raw keyboard/display endpoint. Network and tile callbacks are both driven by the server thread. */
final class SerialEndpoint {

    static final int DEFAULT_BAUD_RATE = 9600;
    static final int MIN_BAUD_RATE = 300;
    static final int MAX_BAUD_RATE = 115200;
    private static final int INPUT_LIMIT = 16384;
    private static final int OUTPUT_LIMIT = 3 * SerialFrame.MAX_DATA_SIZE;
    private static final byte FRAME_ERROR = '~';
    private static final byte[] EMPTY = new byte[0];

    private final BufferedSerialDevice port = new BufferedSerialDevice();
    private SerialLine line;
    private long tick;
    private long lastSentTick = Long.MIN_VALUE;
    private int address;
    private int baudRate;
    private boolean frameError;
    private byte[] restored = EMPTY;

    SerialEndpoint() {
        configure(SerialFrame.getRandomAddress(), DEFAULT_BAUD_RATE);
    }

    boolean configure(int address, int baudRate) {
        if (address < 0 || address > SerialFrame.MAX_ADDRESS || baudRate < MIN_BAUD_RATE || baudRate > MAX_BAUD_RATE)
            return false;
        if (address == this.address && baudRate == this.baudRate) return false;
        if (line != null) line.finish(lastSentTick);
        this.address = address;
        this.baudRate = baudRate;
        port.setBaudRate(baudRate);
        line = new SerialLine(port, () -> tick, SerialFrame.macOf(address));
        if (lastSentTick == tick) line.startAfterTransmit(tick);
        return true;
    }

    int address() {
        return address;
    }

    int baudRate() {
        return baudRate;
    }

    boolean input(byte[] bytes) {
        return bytes.length != 0 && port.enqueueInput(bytes, INPUT_LIMIT - line.unsentLength(lastSentTick));
    }

    int write(byte[] bytes, boolean utf8) {
        return port.offerInput(bytes, line.unsentLength(lastSentTick), utf8);
    }

    int receiveValue() {
        return port.receive();
    }

    SerialLine line() {
        return line;
    }

    boolean receive(long now, byte[] frame) {
        tick = now;
        return line.accept(frame);
    }

    byte[] transmit(long now) {
        if (lastSentTick == now) return null;
        tick = now;
        lastSentTick = now;
        return line.frameForTick();
    }

    byte[] output() {
        frameError = false;
        byte[] result = restored;
        restored = EMPTY;
        int length = result.length;
        int value;
        while ((value = port.receive()) != -1) {
            if (length == result.length) result = Arrays.copyOf(result, Math.max(16, 2 * result.length));
            if ((value & BufferedSerialDevice.FRAME_ERROR_FLAG) != 0) {
                frameError = true;
                result[length++] = FRAME_ERROR;
            } else {
                result[length++] = (byte) value;
            }
        }
        return length == result.length ? result : Arrays.copyOf(result, length);
    }

    boolean frameError() {
        return frameError;
    }

    byte[] pendingInput() {
        byte[] unsent = line.unsentData(lastSentTick);
        byte[] queued = port.pendingInput();
        if (unsent.length == 0) return queued;
        byte[] result = Arrays.copyOf(unsent, unsent.length + queued.length);
        System.arraycopy(queued, 0, result, unsent.length, queued.length);
        return result;
    }

    byte[] pendingOutput() {
        byte[] buffered = port.pendingDisplay(FRAME_ERROR);
        byte[] deferred = line.pendingDisplay(FRAME_ERROR);
        byte[] result = Arrays.copyOf(restored, restored.length + buffered.length + deferred.length);
        System.arraycopy(buffered, 0, result, restored.length, buffered.length);
        System.arraycopy(deferred, 0, result, restored.length + buffered.length, deferred.length);
        return result;
    }

    void restore(byte[] input, byte[] output) {
        input(input);
        if (output.length <= OUTPUT_LIMIT) restored = output.clone();
    }
}
