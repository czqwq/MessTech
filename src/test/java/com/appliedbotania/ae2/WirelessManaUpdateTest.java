package com.appliedbotania.ae2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import com.appliedbotania.ae2.WirelessManaUpdate.Offer;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class WirelessManaUpdateTest {

    @Test
    public void sendsChangesAndRevocationOnceAndRefreshesAnUnchangedPositiveBalance() {
        List<Offer> active = List.of(new Offer(1, 23, 100));
        assertTrue(WirelessManaUpdate.due(List.of(), active, 0));
        assertFalse(WirelessManaUpdate.due(active, List.of(new Offer(1, 23, 100)), 10));
        assertTrue(WirelessManaUpdate.due(active, active, 40));
        assertTrue(WirelessManaUpdate.due(active, List.of(new Offer(1, 24, 100)), 10));
        assertTrue(WirelessManaUpdate.due(active, List.of(), 10));
        assertFalse(WirelessManaUpdate.due(List.of(), List.of(), 200));
    }

    @Test
    public void roundTripPreservesBaublesAndExpiresForOldPlayersOrWorlds() {
        WirelessManaUpdate sent = new WirelessManaUpdate(7, -1, List.of(new Offer(3, 10, 25), new Offer(~0, 20, 40)));
        WirelessManaUpdate received = new WirelessManaUpdate();
        ByteBuf buffer = Unpooled.buffer();
        try {
            sent.toBytes(buffer);
            received.fromBytes(buffer);
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
        assertTrue(received.valid(7, -1, 99));
        assertFalse(received.valid(7, -1, 100));
        assertFalse(received.valid(7, -1, -1));
        assertFalse(received.valid(7, 0, 1));
        assertFalse(received.valid(8, -1, 1));
        assertEquals(40, received.available(65, false, offer -> offer.slot() == ~0 && offer.binding() == 20));
        assertEquals(0, received.available(65, true, offer -> offer.slot() == 3));
        assertEquals(65, received.available(65, true, offer -> true));
        assertEquals("a simulation must not spend mana", 65, received.available(65, true, offer -> true));
    }

    @Test
    public void combiningLargeNetworksStopsAtRequestedAmountWithoutOverflow() {
        var update = new WirelessManaUpdate(1, 0, List.of(new Offer(0, 1, 30), new Offer(1, 2, Integer.MAX_VALUE)));
        assertEquals(Integer.MAX_VALUE, update.available(Integer.MAX_VALUE, true, offer -> true));
    }
}
