package com.MessTech.common.machine.steam;

import static org.junit.Assert.assertEquals;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.UUID;

import org.junit.Test;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class MTSteamGogglesTest {

    private final UUID network = UUID.randomUUID();
    private final BigInteger large = BigInteger.ONE.shiftLeft(127)
        .add(BigInteger.valueOf(103));
    private final MTSteamGogglesHistory history = new MTSteamGogglesHistory();

    @Test
    public void syncPreservesExactBalancesAndClearsPreviousNetwork() {
        MTSteamGogglesPacket packet = roundTrip(network, large, 12_345_678_901L);
        assertEquals(network, packet.network);
        assertEquals(large, packet.litres);
        assertEquals(12_345_678_901L, packet.tick);
        history.record(packet.network, packet.litres, packet.tick);
        MTSteamGogglesPacket clear = roundTrip(null, BigInteger.ZERO, 12_345_678_902L);
        history.record(clear.network, clear.litres, clear.tick);
        assertEquals(0, history.size());
        assertEquals(BigInteger.ZERO, history.balance());
    }

    private static MTSteamGogglesPacket roundTrip(UUID owner, BigInteger litres, long tick) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            new MTSteamGogglesPacket(owner, litres, tick).toBytes(buffer);
            MTSteamGogglesPacket decoded = new MTSteamGogglesPacket();
            decoded.fromBytes(buffer);
            assertEquals(0, buffer.readableBytes());
            return decoded;
        } finally {
            buffer.release();
        }
    }

    @Test
    public void historyRetainsTinyChangesOnHugeBalancesAndReplacesDuplicateTicks() {
        history.record(network, large, 0);
        history.record(network, large.add(BigInteger.TEN), 100);
        history.record(network, large.subtract(BigInteger.ONE), 100);
        assertEquals(2, history.size());
        assertEquals(large, history.maximum());
        assertEquals(large.subtract(BigInteger.ONE), history.minimum());
        assertEquals(BigInteger.ONE.negate(), history.delta(6000));
        assertEquals(
            0,
            history.rate(6000)
                .compareTo(new BigDecimal("-0.01")));
    }

    @Test
    public void shortAndLongWindowsMeasureDifferentIntervals() {
        for (int tick = 0; tick <= 72_100; tick += 100) {
            history.record(network, BigInteger.valueOf(tick), tick);
        }
        assertEquals(6000L, history.elapsed(6000));
        assertEquals(72_000L, history.elapsed(72_000));
        assertEquals(BigInteger.valueOf(66_100), history.minimum());
        assertEquals(BigInteger.valueOf(72_100), history.maximum());
        assertEquals(BigInteger.valueOf(72_000), history.delta(72_000));
    }

    @Test
    public void networkChangesClockRollbacksAndSampleGapsStartNewCharts() {
        history.record(network, large, 100);
        UUID other = UUID.randomUUID();
        history.record(other, BigInteger.TEN, 200);
        assertEquals(1, history.size());
        assertEquals(BigInteger.ZERO, history.delta(6000));
        history.record(other, BigInteger.ONE, 10);
        assertEquals(1, history.size());
        history.record(other, large, 500);
        assertEquals(1, history.size());
        assertEquals(large, history.minimum());
        history.clear();
        assertEquals(0, history.size());
    }
}
