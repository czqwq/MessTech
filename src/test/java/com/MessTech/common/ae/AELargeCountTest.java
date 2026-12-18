package com.MessTech.common.ae;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.math.BigInteger;

import org.junit.Test;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class AELargeCountTest {

    @Test
    public void retainsOverflowAndReturnsBelowTheLimitExactly() {
        BigInteger over = AELargeCount.increment(Long.MAX_VALUE, null, 1);
        assertEquals(AELargeCount.LONG_MAX.add(BigInteger.ONE), over);
        BigInteger doubled = AELargeCount.increment(Long.MAX_VALUE, over, Long.MAX_VALUE);
        assertEquals(
            BigInteger.ONE.shiftLeft(64)
                .subtract(BigInteger.ONE),
            doubled);
        assertEquals(over, AELargeCount.decrement(Long.MAX_VALUE, doubled, Long.MAX_VALUE));
        BigInteger normal = AELargeCount.decrement(Long.MAX_VALUE, over, 65);
        assertEquals(Long.MAX_VALUE - 64, AELargeCount.project(normal));
        assertEquals(AELargeCount.LONG_MAX.add(BigInteger.ONE), AELargeCount.decrement(0, null, Long.MIN_VALUE));
        assertNull(AELargeCount.increment(64, null, -64));
        assertNull(AELargeCount.increment(-64, null, 1));
        assertNull(AELargeCount.decrement(64, null, 64));
        assertNull(AELargeCount.increment(Long.MAX_VALUE - 1, null, 1));
    }

    @Test
    public void projectsOnlyThePublicQuantity() {
        assertEquals(Long.MAX_VALUE, AELargeCount.project(AELargeCount.LONG_MAX));
        assertEquals(Long.MAX_VALUE, AELargeCount.project(AELargeCount.LONG_MAX.add(BigInteger.ONE)));
        assertEquals(Long.MAX_VALUE, AELargeCount.project(AELargeCount.LONG_MAX.multiply(BigInteger.TEN)));
        assertEquals(Long.MAX_VALUE - 1, AELargeCount.project(AELargeCount.LONG_MAX.subtract(BigInteger.ONE)));
        assertEquals(-64, AELargeCount.project(BigInteger.valueOf(-64)));
    }

    @Test
    public void packetPreservesExactCountsAndFollowingEntry() throws IOException {
        BigInteger[] amounts = { AELargeCount.LONG_MAX.add(BigInteger.ONE),
            AELargeCount.LONG_MAX.multiply(BigInteger.valueOf(2)), BigInteger.TEN.pow(40)
                .add(BigInteger.valueOf(12345)) };
        ByteBuf buffer = Unpooled.buffer();
        try {
            for (BigInteger amount : amounts) AELargeCount.write(buffer, amount);
            buffer.writeInt(0x12345678);
            for (BigInteger amount : amounts) assertEquals(amount, AELargeCount.read(buffer));
            assertEquals(0x12345678, buffer.readInt());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    public void rejectsTruncatedOrInvalidPacketCounts() {
        ByteBuf buffer = Unpooled.buffer();
        try {
            assertThrows(IOException.class, () -> AELargeCount.read(buffer));
            buffer.writeShort(0);
            assertThrows(IOException.class, () -> AELargeCount.read(buffer));
            buffer.clear()
                .writeShort(257);
            assertThrows(IOException.class, () -> AELargeCount.read(buffer));
            buffer.clear()
                .writeShort(9)
                .writeLong(Long.MAX_VALUE);
            assertThrows(IOException.class, () -> AELargeCount.read(buffer));
            buffer.clear()
                .writeShort(1)
                .writeByte(0xff);
            assertThrows(IOException.class, () -> AELargeCount.read(buffer));
            assertThrows(IOException.class, () -> AELargeCount.write(buffer, AELargeCount.LONG_MAX));
        } finally {
            buffer.release();
        }
    }

    @Test
    public void compactLabelsExtendPastExaWithoutDoubleRounding() {
        assertEquals("9.2E", AELargeCount.format(AELargeCount.LONG_MAX.add(BigInteger.ONE), 4));
        assertEquals("9E", AELargeCount.format(AELargeCount.LONG_MAX.add(BigInteger.ONE), 3));
        assertEquals("12E", AELargeCount.format(new BigInteger("12000000000000000000"), 4));
        assertEquals("18E", AELargeCount.format(AELargeCount.LONG_MAX.multiply(BigInteger.valueOf(2)), 4));
        assertEquals(
            "999E",
            AELargeCount.format(
                BigInteger.TEN.pow(21)
                    .subtract(BigInteger.ONE),
                4));
        assertEquals("1Z", AELargeCount.format(BigInteger.TEN.pow(21), 4));
        assertEquals("1Q", AELargeCount.format(BigInteger.TEN.pow(30), 4));
        assertEquals("1e40", AELargeCount.format(BigInteger.TEN.pow(40), 4));
    }

    @Test
    public void ceilingDivisionAcceptsMaximumRequests() {
        long[] amounts = { 0, 1, 999, 1000, Long.MAX_VALUE - 999, Long.MAX_VALUE };
        long[] divisors = { 1, 2, 1000, Long.MAX_VALUE };
        for (long amount : amounts) {
            for (long divisor : divisors) {
                BigInteger a = BigInteger.valueOf(amount);
                BigInteger b = BigInteger.valueOf(divisor);
                long expected = a.add(b)
                    .subtract(BigInteger.ONE)
                    .divide(b)
                    .longValueExact();
                assertEquals(expected, AELargeCount.ceilDiv(amount, divisor));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> AELargeCount.ceilDiv(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> AELargeCount.ceilDiv(1, 0));
    }
}
