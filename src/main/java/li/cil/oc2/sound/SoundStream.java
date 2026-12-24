/* SPDX-License-Identifier: MIT */

package li.cil.oc2.sound;

import java.nio.ByteBuffer;
import java.util.function.LongSupplier;

import li.cil.sedna.api.device.audio.AudioSink;

/**
 * The worker thread hands off signed PCM here. Only the server tick reads the queue. As in OC2's
 * SoundCardDevice, late audio is discarded from the head, keeping at most one 250 ms network frame.
 * RPC tones advance once per tick even if other cards consume this tick's send slots.
 */
final class SoundStream implements AudioSink {

    static final int LOW_RATE = 11025;
    static final int HIGH_RATE = 22050;
    static final int MAX_SAMPLES = HIGH_RATE / 4;
    private static final long MAX_AGE_NANOS = 250_000_000L;

    private final byte[] buffer = new byte[MAX_SAMPLES];
    private final LongSupplier clock;
    private int end;
    private int size;
    private int rate;
    private long writtenAt;

    // RPC tones are generated in tick-sized portions. A five-second beep consumes the same space as a short one.
    private int frequency;
    private int toneLength;
    private int position;
    private boolean stopRequested;

    SoundStream() {
        this(System::nanoTime);
    }

    SoundStream(LongSupplier clock) {
        this.clock = clock;
    }

    static boolean supports(int sampleRate) {
        return sampleRate == LOW_RATE || sampleRate == HIGH_RATE;
    }

    @Override
    public synchronized void write(ByteBuffer samples, int sampleRate) {
        if (!supports(sampleRate)) return;
        int count = samples.remaining() / 2;
        if (count == 0) return;
        // A hardware write takes priority over an RPC tone. Never combine frames of different sample rates.
        if (toneLength != 0) {
            toneLength = 0;
            size = end = 0;
        }
        long now = clock.getAsLong();
        if (sampleRate != rate || now - writtenAt > MAX_AGE_NANOS) {
            end = 0;
            size = 0;
            rate = sampleRate;
        }
        int keep = sampleRate / 4;
        int first = Math.max(0, count - keep);
        for (int i = first; i < count; i++) {
            buffer[end] = MuLaw.encode(samples.getShort(samples.position() + 2 * i));
            end = (end + 1) % buffer.length;
        }
        size = Math.min(keep, size + count - first);
        writtenAt = now;
    }

    synchronized boolean play(byte[] data, int sampleRate) {
        if (!supports(sampleRate) || data == null || data.length == 0 || data.length > sampleRate / 4) {
            throw new IllegalArgumentException("Expected 1..250 ms of 11025 or 22050 Hz mono mu-law audio");
        }
        if (busy()) return false;
        System.arraycopy(data, 0, buffer, 0, data.length);
        size = data.length;
        end = size % buffer.length;
        rate = sampleRate;
        writtenAt = clock.getAsLong();
        return true;
    }

    synchronized boolean beep(int hz, int milliseconds) {
        if (hz < 20 || hz > 2000 || milliseconds < 50 || milliseconds > 5000) {
            throw new IllegalArgumentException("Expected 20..2000 Hz and 50..5000 ms");
        }
        if (busy()) return false;
        frequency = hz;
        rate = LOW_RATE;
        toneLength = milliseconds * LOW_RATE / 1000;
        position = 0;
        return true;
    }

    synchronized void stop() {
        toneLength = size = end = 0;
        stopRequested = true;
    }

    private boolean busy() {
        expire();
        return size != 0 || toneLength != 0;
    }

    private void expire() {
        if (size > 0 && clock.getAsLong() - writtenAt > MAX_AGE_NANOS) size = end = 0;
    }

    /** A stop always precedes new audio, including a stop followed by a new play in the same server tick. */
    synchronized boolean advance(boolean listening) {
        boolean stop = stopRequested;
        stopRequested = false;
        if (listening) expire();
        else size = end = 0;
        if (toneLength != 0) synthesize(listening);
        return stop;
    }

    synchronized boolean pending() {
        return stopRequested || size != 0 || toneLength != 0;
    }

    Frame poll() {
        return poll(MAX_SAMPLES);
    }

    /** Leave unsent samples in the bounded ring until more budget is available or they age out. */
    synchronized Frame poll(int maxSamples) {
        expire();
        if (size == 0 || maxSamples < Math.min(size, rate / 20)) return null;
        int count = Math.min(maxSamples, size);
        byte[] chunk = new byte[count];
        int start = (end + buffer.length - size) % buffer.length;
        int head = Math.min(count, buffer.length - start);
        System.arraycopy(buffer, start, chunk, 0, head);
        System.arraycopy(buffer, 0, chunk, head, count - head);
        size -= count;
        if (size == 0) end = 0;
        return new Frame(rate, chunk);
    }

    private void synthesize(boolean listening) {
        int nextTick = ((position * 20 + LOW_RATE - 1) / LOW_RATE) + 1;
        int next = Math.min(toneLength, nextTick * LOW_RATE / 20);
        if (listening) {
            double step = 2 * Math.PI * frequency / LOW_RATE;
            size = Math.min(LOW_RATE / 4, size + next - position);
            for (; position < next; position++) {
                // Ramp both ends to avoid a click when a tone ends mid-cycle.
                int fade = Math.min(32, Math.min(position, toneLength - 1 - position));
                buffer[end] = MuLaw.encode((int) (Math.sin(step * position) * (256 * fade)));
                end = (end + 1) % buffer.length;
            }
            writtenAt = clock.getAsLong();
        } else {
            position = next;
        }
        if (position == toneLength) toneLength = 0;
    }

    static final class Frame {

        static final Frame STOP = new Frame(0, new byte[0]);
        final int rate;
        final byte[] data;

        Frame(int rate, byte[] data) {
            this.rate = rate;
            this.data = data;
        }
    }
}
