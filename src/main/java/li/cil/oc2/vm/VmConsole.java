/* SPDX-License-Identifier: MIT */

package li.cil.oc2.vm;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

import li.cil.sedna.api.device.serial.SerialDevice;

/** A bounded handoff between Minecraft input packets, the guest UART and the terminal broadcast. */
final class VmConsole {

    private static final int BUFFER_SIZE = 32 * 1024;
    static final int CAPACITY = 2 * BUFFER_SIZE;
    private static final byte[] EMPTY = new byte[0];

    private final byte[] input = new byte[BUFFER_SIZE];
    private final byte[] output = new byte[BUFFER_SIZE];
    private int head;
    private volatile int pending;
    private int written;

    synchronized void input(byte[] bytes) {
        // Do not truncate a packet mid-escape sequence or grow a queue on behalf of a stalled guest.
        if (bytes.length > input.length - pending) return;
        int offset = (head + pending) % input.length;
        int first = Math.min(input.length - offset, bytes.length);
        System.arraycopy(bytes, 0, input, offset, first);
        System.arraycopy(bytes, first, input, 0, bytes.length - first);
        pending += bytes.length;
    }

    void transfer(SerialDevice uart) {
        if (pending > 0) {
            synchronized (this) {
                while (pending > 0 && uart.canPutByte()) {
                    uart.putByte(input[head]);
                    head = (head + 1) % input.length;
                    pending--;
                }
            }
        }
        uart.flush();
        while (written < output.length) {
            int value = uart.read();
            if (value < 0) break;
            output[written++] = (byte) value;
        }
    }

    boolean outputFull() {
        return written == output.length;
    }

    byte[] drain() {
        if (written == 0) return EMPTY;
        byte[] bytes = Arrays.copyOf(output, written);
        written = 0;
        return bytes;
    }

    synchronized void write(DataOutputStream out) throws IOException {
        out.writeInt(pending);
        int first = Math.min(input.length - head, pending);
        out.write(input, head, first);
        out.write(input, 0, pending - first);
        out.writeInt(written);
        out.write(output, 0, written);
    }

    synchronized void read(DataInputStream in) throws IOException {
        head = 0;
        pending = readBytes(in, input);
        written = readBytes(in, output);
    }

    private static int readBytes(DataInputStream in, byte[] destination) throws IOException {
        int count = in.readInt();
        if (count < 0 || count > destination.length) throw new MountContext.Failure("state_lost");
        in.readFully(destination, 0, count);
        return count;
    }
}
