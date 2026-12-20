/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet.l3;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

import org.junit.Before;
import org.junit.Test;

import li.cil.oc2.inet.l2.LinkLocalLayer;
import li.cil.oc2.inet.l4.AbstractSession;
import li.cil.oc2.inet.l4.SessionLayer;
import li.cil.oc2.inet.l4.SessionLimits;
import li.cil.oc2.inet.l4.StreamSession;
import li.cil.oc2.inet.l4.TcpHeader;
import li.cil.oc2.inet.l4.TokenBucket;
import li.cil.oc2.inet.l4.TransportLayer;
import li.cil.oc2.inet.util.InternetUtils;

/** Drive the Ethernet stack in memory. The session endpoint below never touches a real socket. */
public class GatewayFrameTest implements SessionLayer {

    private static final int GUEST = 0xC0A80002;
    private static final int GATEWAY = 0xC0A800FE;
    private static final int ALLOWED = 0x08080808;
    private static final int GUEST_MAC = 0x02030405;

    private final SessionLimits limits = new SessionLimits(16, 16);
    private LinkLocalLayer link;
    private int gatewayMac;
    private int sent;
    private byte payload;

    @Before
    public void createStack() {
        AddressFilter filter = new AddressFilter(Collections.singleton("8.8.8.8"));
        filter.excludeLocalNetworks(Collections.singletonList(new AddressFilter.Subnet(0xC0A80001, 24)));
        TransportLayer transport = new TransportLayer(
            this,
            limits,
            new TokenBucket(16, 4),
            () -> 1,
            StreamSession.TcpConfig.DEFAULT,
            TimeUnit.SECONDS.toNanos(60));
        link = new LinkLocalLayer(new NetworkLayer(transport, filter), GATEWAY);
    }

    @Override
    public void receiveSession(Receiver receiver) {}

    @Override
    public void sendSession(AbstractSession session, ByteBuffer data) {
        if (session.isClosed()) return;
        sent++;
        if (data != null) payload = data.get();
        if (session instanceof StreamSession stream) stream.connect();
    }

    @Test
    public void framesRequireArpAndTheConfiguredGateway() {
        link.sendEthernetFrame(arpRequest(GUEST + 1));
        assertFalse(link.receiveEthernetFrame(ByteBuffer.allocate(LinkLocalLayer.FRAME_SIZE)));
        learnGateway();
        ByteBuffer data = datagram(ALLOWED, 53);
        data.putInt(8, GUEST_MAC + 1);
        link.sendEthernetFrame(data);
        data = datagram(ALLOWED, 53);
        data.putShort(0, (short) 0xFFFF);
        data.putInt(2, 0xFFFFFFFF);
        link.sendEthernetFrame(data);
        link.sendEthernetFrame(datagram(ALLOWED, 80));
        assertEquals(0, sent);
        link.sendEthernetFrame(datagram(ALLOWED, 53));
        assertEquals(1, sent);
        assertEquals(42, payload);
        assertEquals(1, limits.getUsed());
        link.onStop();
        assertEquals(0, limits.getUsed());
    }

    @Test
    public void prohibitedAddressProducesOnlyAVirtualError() {
        learnGateway();
        link.sendEthernetFrame(datagram(0x7F000001, 53));
        assertEquals(0, sent);
        assertEquals(0, limits.getUsed());
        ByteBuffer reply = ByteBuffer.allocate(LinkLocalLayer.FRAME_SIZE);
        assertTrue(link.receiveEthernetFrame(reply));
        assertEquals(GUEST_MAC, reply.getInt(2));
        assertEquals(GUEST, reply.getInt(30));
        assertEquals(1, reply.get(23));
        assertEquals(3, reply.get(34));
        assertEquals(13, reply.get(35));
        reply.position(14);
        assertEquals(0, InternetUtils.rfc1071Checksum(reply, 20));
        assertEquals(0, InternetUtils.rfc1071Checksum(reply));
    }

    @Test
    public void truncationAndFragmentsNeverReachTheSessionLayer() {
        learnGateway();
        for (int length = 0; length < 43; ++length) {
            ByteBuffer data = datagram(ALLOWED, 53);
            data.limit(length);
            link.sendEthernetFrame(data);
        }
        ByteBuffer fragment = datagram(ALLOWED, 53);
        fragment.putShort(20, (short) 0x2000);
        link.sendEthernetFrame(fragment);
        assertEquals(0, sent);
        assertEquals(0, limits.getUsed());
    }

    @Test
    public void guestReceivesSynAckAfterVirtualConnection() {
        learnGateway();
        ByteBuffer data = ipv4(ALLOWED, 6, 20);
        data.putShort((short) 3000)
            .putShort((short) 443);
        TcpHeader syn = new TcpHeader();
        syn.clear();
        syn.sequenceNumber = 100;
        syn.syn = true;
        syn.window = 8192;
        syn.write(data);
        data.flip();
        link.sendEthernetFrame(data);
        assertEquals(1, sent);
        ByteBuffer reply = ByteBuffer.allocate(LinkLocalLayer.FRAME_SIZE);
        assertTrue(link.receiveEthernetFrame(reply));
        assertEquals(GUEST, reply.getInt(30));
        assertEquals(443, reply.getShort(34));
        assertEquals(3000, reply.getShort(36));
        reply.position(38);
        TcpHeader result = new TcpHeader();
        assertTrue(result.read(reply));
        assertTrue(result.syn && result.ack);
        assertEquals(101, result.acknowledgmentNumber);
        reply.position(34);
        assertEquals(0, InternetUtils.transportRfc1071Checksum(reply, ALLOWED, GUEST, (byte) 6));
        link.onStop();
        assertEquals(0, limits.getUsed());
    }

    private void learnGateway() {
        link.sendEthernetFrame(arpRequest(GATEWAY));
        ByteBuffer reply = ByteBuffer.allocate(LinkLocalLayer.FRAME_SIZE);
        assertTrue(link.receiveEthernetFrame(reply));
        assertEquals(42, reply.remaining());
        assertEquals(GUEST_MAC, reply.getInt(2));
        assertEquals(2, reply.getShort(20));
        assertEquals(GATEWAY, reply.getInt(28));
        assertEquals(GUEST, reply.getInt(38));
        gatewayMac = reply.getInt(8);
    }

    private ByteBuffer arpRequest(int destination) {
        ByteBuffer frame = ByteBuffer.allocate(42);
        frame.putShort((short) 0xFFFF)
            .putInt(-1);
        frame.putShort((short) 0x0201)
            .putInt(GUEST_MAC)
            .putShort((short) 0x0806);
        frame.putInt(0x00010800)
            .putShort((short) 0x0604)
            .putShort((short) 1);
        frame.putShort((short) 0x0201)
            .putInt(GUEST_MAC)
            .putInt(GUEST);
        frame.putShort((short) 0)
            .putInt(0)
            .putInt(destination);
        frame.flip();
        return frame;
    }

    private ByteBuffer ipv4(int destination, int protocol, int size) {
        ByteBuffer frame = ByteBuffer.allocate(34 + size);
        frame.putShort((short) 0x0242)
            .putInt(gatewayMac);
        frame.putShort((short) 0x0201)
            .putInt(GUEST_MAC)
            .putShort((short) 0x0800);
        frame.putShort((short) 0x4500)
            .putShort((short) (20 + size))
            .putInt(0);
        frame.put((byte) 64)
            .put((byte) protocol)
            .putShort((short) 0);
        frame.putInt(GUEST)
            .putInt(destination);
        return frame;
    }

    private ByteBuffer datagram(int destination, int port) {
        ByteBuffer frame = ipv4(destination, 17, 9);
        frame.putShort((short) 3000)
            .putShort((short) port);
        frame.putShort((short) 9)
            .putShort((short) 0)
            .put((byte) 42);
        frame.flip();
        return frame;
    }
}
