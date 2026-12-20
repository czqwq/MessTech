/* SPDX-License-Identifier: MIT */

package li.cil.oc2.serial;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import org.junit.Before;
import org.junit.Test;

import li.cil.ceres.BinarySerialization;

public final class SerialLineTests {

    private static final int B300 = 300;
    private static final int B1200 = 1200;
    private static final int B9600 = 9600;
    private static final int B19200 = 19200;
    private static final int B115200 = 115200;

    private long tick;
    private Endpoint a;
    private Endpoint b;

    @Before
    public void setUp() {
        tick = 1;
        a = new Endpoint(1, B9600);
        b = new Endpoint(2, B9600);
    }

    @Test
    public void everyEndpointOnTheSegmentHearsEveryOther() {
        final Endpoint c = new Endpoint(3, B9600);

        a.write("hi");
        segment(a, b, c);

        assertEquals("the wire is multi-drop, not a pair of endpoints", "hi", b.read());
        assertEquals("hi", c.read());
        assertEquals("and a endpoint does not hear itself", "", a.read());
    }

    @Test
    public void bytesSurviveTheRoundTrip() {
        a.write("the quick brown fox");
        segment(a, b);

        assertEquals("the quick brown fox", b.read());
        assertEquals(0, b.noiseCount());
        assertEquals(0, b.rxErrorCount());
    }

    @Test
    public void whatArrivesInATickIsHeldUntilTheTickIsOver() {
        a.write("hi");
        final List<byte[]> frames = new ArrayList<>();
        collect(frames, a);
        frames.forEach(b::receive);

        assertEquals("a later burst in the same tick may still damage it", "", Uart.drain(b.port));

        tick++;
        assertEquals("hi", b.read());
    }

    @Test
    public void lineRateCapsHowMuchATickCarries() {
        a.write("x".repeat(100));
        segment(a, b);

        assertEquals(
            48,
            b.read()
                .length());

        segment(a, b);
        assertEquals(
            "the rest follows at the same rate",
            48,
            b.read()
                .length());
    }

    @Test
    public void slowLineStillGetsAByteOut() {
        final Endpoint slowA = new Endpoint(1, B300);
        final Endpoint slowB = new Endpoint(2, B300);

        slowA.write("abcd");

        final StringBuilder received = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            segment(slowA, slowB);
            received.append(slowB.read());
        }

        assertEquals("300 baud is under a byte per tick, but not zero", "abcd", received.toString());
    }

    @Test
    public void fullBurstAtALowRateArrivesClean() {
        final Endpoint slowA = new Endpoint(1, B300);
        final Endpoint slowB = new Endpoint(2, B300);

        slowA.write("ab");
        segment(slowA, slowB);

        assertEquals("ab", slowB.read());
        assertEquals("what one sender can put on the line in a tick is not an overload", 0, slowB.rxErrorCount());
    }

    @Test
    public void endpointStrappedToAnotherRateHearsNoise() {
        final Endpoint fast = new Endpoint(2, B19200);

        a.write("hello");
        segment(a, fast);

        assertEquals(1, fast.noiseCount());
        assertTrue("a rate mismatch is line noise, not a clean read", fast.hasFramingError());
    }

    @Test
    public void mismatchedRateArrivesAsGarbageOfTheLengthThisPortSamples() {
        final Endpoint slow = new Endpoint(2, B1200);

        a.write("x".repeat(48));
        segment(a, slow);

        final String heard = slow.read();
        assertEquals("1200 baud samples an eighth of what 9600 baud sent", 6, heard.length());
        assertTrue(slow.hasFramingError());
    }

    @Test
    public void fasterPeerAtTheWrongRateIsNoiseNotAnOverload() {
        final Endpoint fast = new Endpoint(3, B19200);

        fast.write("x".repeat(96));
        segment(fast, b);

        assertEquals(1, b.noiseCount());
        assertEquals("the burst is too much for 9600 baud, but the rate is what is wrong", 0, b.rxErrorCount());
    }

    @Test
    public void talkingOverEachOtherDamagesEverythingInTheTick() {
        final Endpoint c = new Endpoint(3, B9600);

        a.write("x".repeat(48));
        c.write("y".repeat(48));

        final List<byte[]> frames = new ArrayList<>();
        collect(frames, a);
        collect(frames, c);
        frames.forEach(b::receive);
        tick++;

        assertEquals("one damaged tick, not one damaged burst", 1, b.rxErrorCount());
        final String heard = b.read();
        assertEquals("the listener samples one tick of line", 48, heard.length());
        assertTrue(b.hasFramingError());
    }

    @Test
    public void everyEndpointAgreesOnACollision() {
        final Endpoint c = new Endpoint(3, B9600);

        a.write("x".repeat(48));
        c.write("y".repeat(48));
        segment(a, b, c);

        assertEquals("a sender should find out it was stepped on", 1, a.txErrorCount());
        assertEquals("and so should the other one", 1, c.txErrorCount());
        assertEquals("the interface that only listened sent nothing", 0, b.txErrorCount());
        assertEquals("what the listener saw is the other side of it", 1, b.rxErrorCount());
        assertTrue("the senders hear the damage too, no one gets a clean copy", a.hasFramingError());
        assertTrue(c.hasFramingError());
    }

    @Test
    public void everyEndpointAgreesOnWhereTheLineLimitIs() {
        assertTheLineLimitIsShared(B9600, 48);
        assertTheLineLimitIsShared(B115200, 576);
    }

    @Test
    public void receivingBeforeSendingInATickIsStillACollision() {
        final Endpoint c = new Endpoint(3, B9600);

        a.write("x".repeat(40));
        b.write("y".repeat(40));

        final List<byte[]> fromA = new ArrayList<>();
        collect(fromA, a);
        fromA.forEach(b::receive);

        final List<byte[]> fromB = new ArrayList<>();
        collect(fromB, b);
        assertEquals("b still sends in the tick it already heard a in", 1, fromB.size());

        fromB.forEach(a::receive);
        fromA.forEach(c::receive);
        fromB.forEach(c::receive);
        tick++;

        assertEquals(1, a.txErrorCount());
        assertEquals(1, b.txErrorCount());
        assertEquals(1, c.rxErrorCount());
    }

    @Test
    public void rateChangeAfterSendingDoesNotChangeTheVerdict() {
        a.write("hello");
        b.write("world");

        final List<byte[]> fromA = new ArrayList<>();
        collect(fromA, a);
        final List<byte[]> fromB = new ArrayList<>();
        collect(fromB, b);

        a.setBaudRate(B19200);

        fromB.forEach(a::receive);
        fromA.forEach(b::receive);
        tick++;

        assertEquals("the tick is judged at the rate a sent at", 0, a.noiseCount());
        assertEquals(0, a.txErrorCount());
        assertEquals("world", a.read());
        assertEquals(0, b.txErrorCount());
    }

    @Test
    public void rateChangeBeforeTheTickIsOverDoesNotChangeTheVerdict() {
        final Endpoint c = new Endpoint(3, B9600);

        a.write("x".repeat(48));
        c.write("y".repeat(10));

        final List<byte[]> frames = new ArrayList<>();
        collect(frames, a);
        collect(frames, c);
        frames.forEach(b::receive);

        b.setBaudRate(B115200);
        tick++;

        assertEquals("58 bytes overloaded a 9600 baud tick, whatever the rate is now", 1, b.rxErrorCount());
    }

    @Test
    public void whatArrivedBeforeAGapIsStillDelivered() {
        a.write("hi");
        final List<byte[]> frames = new ArrayList<>();
        collect(frames, a);
        frames.forEach(b::receive);

        tick += 5;

        assertEquals("hi", b.read());
    }

    @Test
    public void talkingWhileTrafficAtAnotherRateArrivesIsACollision() {
        final Endpoint fast = new Endpoint(3, B19200);

        a.write("ping");
        fast.write("pong");
        segment(a, b, fast);

        assertEquals("the line was disturbed while a talked, however little it was", 1, a.txErrorCount());
        assertEquals(1, fast.txErrorCount());
        assertEquals(1, a.noiseCount());
        assertEquals(1, b.noiseCount());
        assertTrue("the listener at a's rate does not get a's burst clean either", b.hasFramingError());
    }

    @Test
    public void talkingAloneIsNotACollision() {
        a.write("x".repeat(48));
        segment(a, b);
        segment(a, b);

        assertEquals("nobody else was talking", 0, a.txErrorCount());

        tick++;
        a.write("y".repeat(96));
        segment(a, b);
        segment(a, b);

        assertEquals(0, a.txErrorCount());
    }

    @Test
    public void shortBurstsThatFitDoNotCollide() {
        final Endpoint c = new Endpoint(3, B9600);

        a.write("ping");
        c.write("pong");
        segment(a, b, c);

        assertEquals("the line had room for both", 0, a.txErrorCount());
        assertEquals(0, c.txErrorCount());
        assertEquals(0, b.rxErrorCount());
        assertEquals("pong", a.read());
        assertEquals("pingpong", b.read());
    }

    @Test
    public void takingTurnsKeepsTheSegmentClean() {
        final Endpoint c = new Endpoint(3, B9600);

        a.write("x".repeat(48));
        segment(a, b, c);
        assertEquals(0, b.rxErrorCount());

        c.write("y".repeat(48));
        segment(a, b, c);

        assertEquals("one sender per tick fits", 0, b.rxErrorCount());
        assertEquals(0, a.txErrorCount());
        assertEquals(0, c.txErrorCount());
    }

    @Test
    public void guestThatReadsEveryTickLosesNothing() {
        for (int i = 0; i < 4; i++) {
            a.write("x".repeat(48));
            segment(a, b);
            assertEquals(
                48,
                b.read()
                    .length());
        }

        assertEquals(0, b.overrunCount());
    }

    @Test
    public void guestThatDoesNotReadForTwoTicksLosesBytes() {
        for (int i = 0; i < 4; i++) {
            a.write("x".repeat(48));
            segment(a, b);
        }

        assertEquals(80, b.overrunCount());
        assertEquals("what was kept is the oldest data, not a mix", "x".repeat(112), b.read());
    }

    @Test
    public void whatTheCountersSawSurvivesASave() {
        final Endpoint c = new Endpoint(3, B9600);

        a.write("x".repeat(48));
        c.write("y".repeat(48));
        segment(a, b, c);

        assertEquals(1, a.txErrorCount());
        assertEquals(1, b.rxErrorCount());

        assertEquals(1, roundTrip(a.line, new BufferedSerialDevice()).getTxErrorCount());
        assertEquals(1, roundTrip(b.line, new BufferedSerialDevice()).getRxErrorCount());
    }

    @Test
    public void whatArrivedInTheLastTickSurvivesASave() {
        a.write("hi");
        final List<byte[]> frames = new ArrayList<>();
        collect(frames, a);
        frames.forEach(b::receive);

        final BufferedSerialDevice port = new BufferedSerialDevice();
        final SerialLine restored = roundTrip(b.line, port);
        tick++;
        restored.currentTick();

        assertEquals("the burst is delivered once the tick is over", "hi", Uart.drain(port));
    }

    @Test
    public void nothingIsSentWithoutTraffic() {
        assertNull(a.line.frameForTick());
    }

    @Test
    public void foreignTrafficIsIgnored() {
        b.line.writeEthernetFrame(new byte[64]);
        tick++;

        assertEquals("", b.read());
        assertEquals(0, b.noiseCount());
    }

    private void segment(final Endpoint... endpoints) {
        final List<byte[]> frames = new ArrayList<>();
        for (final Endpoint endpoint : endpoints) {
            collect(frames, endpoint);
        }
        for (final byte[] frame : frames) {
            for (final Endpoint endpoint : endpoints) {
                endpoint.receive(frame);
            }
        }
        tick++;
    }

    private static void collect(final List<byte[]> frames, final Endpoint endpoint) {
        endpoint.port.step(0);
        final byte[] frame = endpoint.line.frameForTick();
        if (frame != null) {
            frames.add(frame);
        }
    }

    private void assertTheLineLimitIsShared(final int baudRate, final int limit) {
        final Endpoint sender = new Endpoint(1, baudRate);
        final Endpoint other = new Endpoint(2, baudRate);
        final Endpoint listener = new Endpoint(3, baudRate);

        sender.write("x".repeat(limit - 1));
        other.write("y");
        segment(sender, other, listener);

        assertEquals("exactly one tick of line is not a collision", 0, sender.txErrorCount());
        assertEquals(0, other.txErrorCount());
        assertEquals(0, listener.rxErrorCount());
        assertEquals(
            limit,
            listener.read()
                .length());

        tick++;
        sender.write("x".repeat(limit - 1));
        other.write("yy");
        segment(sender, other, listener);

        assertEquals("one byte more is", 1, sender.txErrorCount());
        assertEquals(1, other.txErrorCount());
        assertEquals(1, sender.rxErrorCount());
        assertEquals(1, other.rxErrorCount());
        assertEquals(1, listener.rxErrorCount());
    }

    private SerialLine roundTrip(final SerialLine line, final BufferedSerialDevice port) {
        final SerialLine restored = new SerialLine(port, () -> tick, SerialFrame.macOf(9));
        return BinarySerialization.deserialize(BinarySerialization.serialize(line), restored);
    }

    private final class Endpoint {

        private final BufferedSerialDevice port = new BufferedSerialDevice();
        private final SerialLine line;
        private boolean framingErrorSeen;

        private Endpoint(final int id, final int baudRate) {
            Uart.enableFifo(port);
            setBaudRate(baudRate);

            line = new SerialLine(port, () -> tick, SerialFrame.macOf(id));
        }

        private void setBaudRate(final int baudRate) {
            Uart.setBaudRate(port, baudRate);
        }

        private void write(final String value) {
            for (final byte b : value.getBytes(StandardCharsets.UTF_8)) {
                Uart.write(port, b);
                port.step(0);
            }
        }

        private String read() {
            line.currentTick();
            final StringBuilder result = new StringBuilder();
            port.step(0);
            int status = Uart.lineStatus(port);
            while ((status & Uart.LSR_DR) != 0) {
                framingErrorSeen |= (status & Uart.LSR_FE) != 0;
                result.append(Uart.read(port));
                port.step(0);
                status = Uart.lineStatus(port);
            }
            framingErrorSeen |= (status & Uart.LSR_FE) != 0;
            return result.toString();
        }

        private boolean hasFramingError() {
            line.currentTick();
            port.step(0);
            framingErrorSeen |= (Uart.lineStatus(port) & Uart.LSR_FE) != 0;
            return framingErrorSeen;
        }

        private int overrunCount() {
            line.currentTick();
            return line.getOverrunCount();
        }

        private int rxErrorCount() {
            line.currentTick();
            return line.getRxErrorCount();
        }

        private int txErrorCount() {
            line.currentTick();
            return line.getTxErrorCount();
        }

        private int noiseCount() {
            line.currentTick();
            return line.getNoiseCount();
        }

        private void receive(@Nullable final byte[] frame) {
            if (frame != null) {
                line.writeEthernetFrame(frame);
            }
        }
    }
}
