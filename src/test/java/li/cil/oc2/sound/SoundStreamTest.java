/* SPDX-License-Identifier: MIT */

package li.cil.oc2.sound;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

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
            assertFalse(stream.advance(true));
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
        assertTrue(stream.advance(true));
        assertFalse(stream.advance(true));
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
    public void toneProgressFollowsServerTicksWhenOtherCardsTakeSendSlots() {
        SoundStream immediate = new SoundStream(() -> 0);
        SoundStream deferred = new SoundStream(() -> 0);
        assertTrue(immediate.beep(440, 250));
        assertTrue(deferred.beep(440, 250));
        ByteBuffer reference = ByteBuffer.allocate(11025 / 4);
        for (int i = 0; i < 5; i++) {
            immediate.advance(true);
            reference.put(immediate.poll().data);
            deferred.advance(true);
        }
        assertEquals(0, reference.remaining());
        assertArrayEquals(reference.array(), deferred.poll().data);
        assertFalse(deferred.pending());
        assertTrue(deferred.beep(440, 100));
        deferred.advance(false);
        deferred.advance(false);
        assertFalse(deferred.pending());
        assertNull(deferred.poll());
    }

    @Test
    public void limitedBudgetLeavesUnsentAudioInOrderAndDropsExpiredTails() {
        long[] now = { 0 };
        SoundStream stream = new SoundStream(() -> now[0]);
        byte[] raw = new byte[22050 / 4];
        for (int i = 0; i < raw.length; i++) raw[i] = (byte) i;
        assertTrue(stream.play(raw, 22050));
        assertNull(stream.poll(0));
        assertNull(stream.poll(1101));
        assertArrayEquals(Arrays.copyOfRange(raw, 0, 1102), stream.poll(1102).data);
        assertArrayEquals(Arrays.copyOfRange(raw, 1102, 3002), stream.poll(1900).data);
        assertArrayEquals(Arrays.copyOfRange(raw, 3002, raw.length), stream.poll().data);
        assertTrue(stream.play(raw, 22050));
        stream.poll(1103);
        now[0] += 251_000_000L;
        assertTrue(stream.beep(440, 50));
        assertNull(stream.poll());
        stream.advance(true);
        assertEquals(551, stream.poll().data.length);
    }

    @Test
    public void stopIsDeliveredAheadOfNewOutputAndPaidForWithoutAdditionalTokens() {
        SoundBudget budget = new SoundBudget();
        int samples = 551;
        budget.update((samples + SoundMessage.HEADER_BYTES * 2) * 2, 0);
        assertEquals(samples, budget.payload(true));
        assertEquals(samples + SoundMessage.HEADER_BYTES, budget.payload(false));
        assertTrue(budget.takeFrame(samples, true));
        assertFalse(budget.takeFrame(1, false));
        SoundStream stream = new SoundStream(() -> 0);
        assertTrue(stream.beep(440, 5000));
        stream.advance(true);
        stream.stop();
        assertTrue(stream.play(new byte[] { 1, 2 }, 11025));
        assertTrue(stream.advance(true));
        assertNull(stream.poll(budget.payload(true)));
        assertFalse(stream.advance(true));
        budget.update(65536, 50_000_000L);
        assertArrayEquals(new byte[] { 1, 2 }, stream.poll(budget.payload(true)).data);
        assertFalse(stream.pending());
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
