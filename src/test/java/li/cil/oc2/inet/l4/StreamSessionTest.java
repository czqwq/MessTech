/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet.l4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

/** In-memory checks of guest TCP state, adapted from the MIT OC2 StreamSession tests. */
public class StreamSessionTest {

    private final StreamSession stream = new StreamSession(
        new SessionKey.Stream(0xC0A80002, (short) 40000, 0x08080808, (short) 443),
        StreamSession.TcpConfig.DEFAULT);
    private final TcpHeader incoming = new TcpHeader();
    private final TcpHeader outgoing = new TcpHeader();
    private long now = TimeUnit.SECONDS.toNanos(1);

    @Test
    public void noSynAckBeforeTheBackendConnects() {
        start();
        assertFalse(stream.wantsToSend(now));
        stream.close();
        next();
        assertTrue(outgoing.rst);
        assertTrue(stream.isFinished());
    }

    @Test
    public void firstPayloadMayShareTheHandshakeAck() {
        start();
        stream.connect();
        next();
        incoming.syn = false;
        incoming.ack = true;
        incoming.sequenceNumber++;
        incoming.acknowledgmentNumber = outgoing.sequenceNumber + 1;
        stream.onSegment(incoming, ByteBuffer.wrap(new byte[] { 42 }), now);
        assertEquals(
            1,
            stream.getSendBuffer()
                .remaining());
        assertEquals(
            42,
            stream.getSendBuffer()
                .get());
        next();
        assertEquals(incoming.sequenceNumber + 1, outgoing.acknowledgmentNumber);
    }

    @Test
    public void retransmittedGuestDataIsOnlyDeliveredOnce() {
        establish();
        byte[] bytes = { 1, 2, 3, 4, 5, 6 };
        stream.onSegment(incoming, ByteBuffer.wrap(bytes), now);
        stream.onSegment(incoming, ByteBuffer.wrap(bytes), now);
        ByteBuffer data = stream.getSendBuffer();
        assertEquals(bytes.length, data.remaining());
        byte[] received = new byte[bytes.length];
        data.get(received);
        assertArrayEquals(bytes, received);
        next();
        assertTrue(outgoing.ack);
        assertEquals(incoming.sequenceNumber + bytes.length, outgoing.acknowledgmentNumber);
    }

    @Test
    public void inboundDataIsRetainedUntilAcknowledged() {
        establish();
        byte[] bytes = { 9, 8, 7 };
        stream.getReceiveBuffer()
            .put(bytes);
        assertArrayEquals(bytes, next());
        int first = outgoing.sequenceNumber;
        assertFalse(stream.wantsToSend(now));
        now += TimeUnit.SECONDS.toNanos(1);
        assertArrayEquals(bytes, next());
        assertEquals(first, outgoing.sequenceNumber);
        incoming.acknowledgmentNumber += bytes.length;
        stream.onSegment(incoming, ByteBuffer.allocate(0), now);
        assertEquals(
            0,
            stream.getReceiveBuffer()
                .position());
        stream.finishReceiving();
        next();
        assertTrue(outgoing.fin);
    }

    private void start() {
        incoming.clear();
        incoming.syn = true;
        incoming.window = 8192;
        incoming.sequenceNumber = Integer.MAX_VALUE - 2;
        stream.onSegment(incoming, ByteBuffer.allocate(0), now);
    }

    private void establish() {
        start();
        stream.connect();
        next();
        assertTrue(outgoing.syn && outgoing.ack);
        incoming.syn = false;
        incoming.ack = true;
        incoming.sequenceNumber++;
        incoming.acknowledgmentNumber = outgoing.sequenceNumber + 1;
        stream.onSegment(incoming, ByteBuffer.allocate(0), now);
        assertEquals(SessionState.ESTABLISHED, stream.getState());
    }

    private byte[] next() {
        assertTrue(stream.wantsToSend(now));
        ByteBuffer bytes = ByteBuffer.allocate(2048);
        assertTrue(stream.writeSegment(outgoing, bytes, now));
        bytes.flip();
        TcpHeader parsed = new TcpHeader();
        assertTrue(parsed.read(bytes));
        assertEquals(outgoing.sequenceNumber, parsed.sequenceNumber);
        byte[] payload = new byte[bytes.remaining()];
        bytes.get(payload);
        return payload;
    }
}
