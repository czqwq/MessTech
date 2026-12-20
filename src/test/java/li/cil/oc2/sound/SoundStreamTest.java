/* SPDX-License-Identifier: MIT */

package li.cil.oc2.sound;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.Test;

public class SoundStreamTest {

    @Test
    public void g711MatchesReferenceValuesAndRoundTripsEveryCodeExceptNegativeZero() {
        assertEquals(0, MuLaw.decode((byte) 0xFF));
        assertEquals(0, MuLaw.decode((byte) 0x7F));
        assertEquals(-32124, MuLaw.decode((byte) 0x00));
        assertEquals(32124, MuLaw.decode((byte) 0x80));
        for (int code = 0; code < 256; code++) {
            if (code != 0x7F) assertEquals((byte) code, MuLaw.encode(MuLaw.decode((byte) code)));
        }
        for (int sample = Short.MIN_VALUE; sample <= Short.MAX_VALUE; sample++) {
            assertTrue(Math.abs(MuLaw.decode(MuLaw.encode(sample)) - sample) <= Math.max(4, Math.abs(sample) / 15));
        }
    }

    @Test
    public void ringKeepsNewestQuarterSecondWithoutAdvancingTheGuestBuffer() {
        SoundStream stream = new SoundStream(() -> 0);
        ByteBuffer data = ByteBuffer.allocate(8000)
            .order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 4000; i++) data.putShort(i * 2, (short) i);
        data.position(2000);
        stream.write(data, 22050);
        stream.write(data, 22050);
        assertEquals(2000, data.position());
        SoundStream.Frame frame = stream.poll();
        assertEquals(22050, frame.rate);
        assertEquals(5512, frame.data.length);
        for (int i = 0; i < frame.data.length; i++) {
            assertEquals(MuLaw.encode(1000 + (i + 488) % 3000), frame.data[i]);
        }
        assertNull(stream.poll());
    }

    @Test
    public void rateChangesAndStallsFlushObsoleteFrames() {
        long[] now = { 0 };
        SoundStream stream = new SoundStream(() -> now[0]);
        ByteBuffer data = ByteBuffer.allocate(4)
            .order(ByteOrder.LITTLE_ENDIAN);
        data.putShort(0, (short) 145)
            .putShort(2, (short) 292);
        stream.write(data, 11025);
        stream.write(data, 22050);
        assertArrayEquals(new byte[] { MuLaw.encode(145), MuLaw.encode(292) }, stream.poll().data);
        stream.write(data, 11025);
        now[0] += 300_000_000L;
        stream.write(data, 11025);
        assertEquals(2, stream.poll().data.length);
        stream.write(data, 11025);
        now[0] += 300_000_000L;
        assertNull(stream.poll());
    }

    @Test
    public void rpcToneHasBoundedDurationAndCanBeInterrupted() {
        SoundStream stream = new SoundStream(() -> 0);
        assertTrue(stream.beep(440, 5000));
        assertFalse(stream.beep(440, 100));
        assertFalse(stream.play(new byte[64], 11025));
        int samples = 0;
        int peak = 0;
        for (int i = 0; i < 100; i++) {
            SoundStream.Frame frame = stream.poll();
            assertEquals(11025, frame.rate);
            samples += frame.data.length;
            for (byte sample : frame.data) peak = Math.max(peak, MuLaw.decode(sample));
        }
        assertEquals(11025 * 5, samples);
        assertTrue(peak > 8000);
        assertNull(stream.poll());
        assertTrue(stream.beep(20, 50));
        stream.stop();
        assertSame(SoundStream.Frame.STOP, stream.poll());
        assertNull(stream.poll());
        byte[] raw = new byte[] { -127, -50, 124, 95 };
        assertTrue(stream.play(raw, 11025));
        assertArrayEquals(raw, stream.poll().data);
        assertThrows(IllegalArgumentException.class, () -> stream.beep(440, 5001));
        assertThrows(IllegalArgumentException.class, () -> stream.beep(2001, 100));
        assertThrows(IllegalArgumentException.class, () -> stream.play(new byte[2757], 11025));
        assertThrows(IllegalArgumentException.class, () -> stream.play(new byte[1], 0));
    }

    @Test
    public void serverBudgetUsesElapsedTimeAndLimitsBursts() {
        SoundBudget budget = new SoundBudget();
        budget.update(24576, 0);
        assertTrue(budget.take(12288));
        assertFalse(budget.take(1));
        budget.update(24576, 250_000_000L);
        assertTrue(budget.take(6144));
        assertFalse(budget.take(1));
        budget.update(24576, 5_000_000_000L);
        assertFalse(budget.take(12289));
        budget.update(0, 6_000_000_000L);
        assertFalse(budget.take(1));
    }
}
