package com.MessTech.common.ae;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

import appeng.api.storage.data.IAEStack;
import io.netty.buffer.ByteBuf;

/** Exact aggregate counts, deliberately separate from storage capacities and per-operation request quantities. */
public final class AELargeCount {

    public static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);
    // The low two bits of AEStack's first packet mask are unused (the former priority size).
    public static final int PACKET_FLAG = 1;
    // Bound the extension; AE2's existing per-stack limit still applies to the whole encoded stack.
    private static final int MAX_PACKET_BYTES = 256;
    private static final String SUFFIXES = "kMGTPEZYRQ";

    private AELargeCount() {}

    public static BigInteger large(IAEStack<?> stack) {
        return stack instanceof IAELargeCount count ? count.messtech$getLargeCount() : null;
    }

    public static BigInteger exact(IAEStack<?> stack) {
        BigInteger large = large(stack);
        return large == null ? BigInteger.valueOf(stack.getStackSize()) : large;
    }

    public static long project(BigInteger amount) {
        return amount.compareTo(LONG_MAX) > 0 ? Long.MAX_VALUE : amount.longValueExact();
    }

    /** Null means ordinary signed long arithmetic is sufficient and AE2 can keep its original fast path. */
    public static BigInteger increment(long projected, BigInteger large, long delta) {
        if (large != null) return large.add(BigInteger.valueOf(delta));
        if (delta > 0 && projected > Long.MAX_VALUE - delta) {
            return BigInteger.valueOf(projected)
                .add(BigInteger.valueOf(delta));
        }
        return null;
    }

    public static BigInteger decrement(long projected, BigInteger large, long delta) {
        if (large != null) return large.subtract(BigInteger.valueOf(delta));
        if (delta < 0 && projected > Long.MAX_VALUE + delta) {
            return BigInteger.valueOf(projected)
                .subtract(BigInteger.valueOf(delta));
        }
        return null;
    }

    public static void copy(IAEStack<?> source, IAEStack<?> target) {
        BigInteger large = large(source);
        if (large != null && target instanceof IAELargeCount count) count.messtech$setExactCount(large);
    }

    public static void add(IAEStack<?> target, IAEStack<?> source) {
        if (large(source) != null && target instanceof IAELargeCount count) {
            count.messtech$setExactCount(exact(target).add(exact(source)));
        } else {
            // AEStack's overflow hook also retains the target's existing exact total.
            target.incStackSize(source.getStackSize());
        }
    }

    public static int compare(IAEStack<?> left, IAEStack<?> right) {
        if (large(left) == null && large(right) == null) {
            return Long.compare(left.getStackSize(), right.getStackSize());
        }
        return exact(left).compareTo(exact(right));
    }

    public static void write(ByteBuf buffer, BigInteger amount) throws IOException {
        byte[] bytes = amount.toByteArray();
        if (amount.compareTo(LONG_MAX) <= 0 || bytes.length > MAX_PACKET_BYTES) {
            throw new IOException("Invalid AE aggregate count extension");
        }
        buffer.writeShort(bytes.length);
        buffer.writeBytes(bytes);
    }

    public static BigInteger read(ByteBuf buffer) throws IOException {
        if (buffer.readableBytes() < 2) throw new IOException("Missing AE aggregate count length");
        int length = buffer.readUnsignedShort();
        if (length < 1 || length > MAX_PACKET_BYTES || length > buffer.readableBytes()) {
            throw new IOException("Invalid AE aggregate count length: " + length);
        }
        byte[] bytes = new byte[length];
        buffer.readBytes(bytes);
        BigInteger amount = new BigInteger(bytes);
        if (amount.compareTo(LONG_MAX) <= 0) throw new IOException("AE aggregate count must exceed long");
        return amount;
    }

    /** Compact SI labels without floating-point conversion, with scientific notation beyond the suffix table. */
    public static String format(BigInteger amount, int width) {
        String digits = amount.toString();
        int group = (digits.length() - 1) / 3;
        if (group == 0) return digits;
        if (group > SUFFIXES.length()) {
            return digits.charAt(0) + "e" + (digits.length() - 1);
        }
        int integerDigits = digits.length() - group * 3;
        int decimals = Math.max(0, width - integerDigits - 2);
        String number = new BigDecimal(amount).movePointLeft(group * 3)
            .setScale(decimals, RoundingMode.DOWN)
            .stripTrailingZeros()
            .toPlainString();
        return number + SUFFIXES.charAt(group - 1);
    }

    /** Positive quantity ceil-div without an overflowing intermediate a + b. */
    public static long ceilDiv(long amount, long divisor) {
        if (amount < 0 || divisor <= 0)
            throw new IllegalArgumentException("Expected a nonnegative quantity and positive divisor");
        return amount / divisor + (amount % divisor == 0 ? 0 : 1);
    }
}
