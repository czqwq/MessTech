package com.MessTech.common.machine.steam;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.function.BiConsumer;

/** One continuous wearing session on a single network. Times are server ticks, not client frame times. */
final class MTSteamGogglesHistory {

    static final long RECENT = 5 * 60 * 20L;
    static final long HOURLY = 60 * 60 * 20L;
    private static final long MAX_GAP = 200L;

    private final Deque<Sample> samples = new ArrayDeque<>();
    private UUID network;
    private BigInteger minimum = BigInteger.ZERO;
    private BigInteger maximum = BigInteger.ZERO;

    void clear() {
        samples.clear();
        network = null;
        minimum = maximum = BigInteger.ZERO;
    }

    void record(UUID network, BigInteger litres, long tick) {
        if (network == null || litres == null || litres.signum() < 0) {
            clear();
            return;
        }
        Sample last = samples.peekLast();
        if (last != null) {
            if (!network.equals(this.network) || tick < last.tick || tick - last.tick > MAX_GAP) {
                clear();
            } else if (tick == last.tick) {
                samples.removeLast();
            }
        }
        this.network = network;
        samples.addLast(new Sample(tick, litres));
        while (tick - samples.getFirst().tick > HOURLY) samples.removeFirst();
        minimum = maximum = litres;
        for (var points = samples.descendingIterator(); points.hasNext();) {
            Sample point = points.next();
            if (tick - point.tick > RECENT) break;
            minimum = minimum.min(point.litres);
            maximum = maximum.max(point.litres);
        }
    }

    int size() {
        return samples.size();
    }

    BigInteger balance() {
        return samples.isEmpty() ? BigInteger.ZERO : samples.getLast().litres;
    }

    BigInteger minimum() {
        return minimum;
    }

    BigInteger maximum() {
        return maximum;
    }

    private Sample start(long windowTicks) {
        Sample last = samples.getLast();
        for (Sample sample : samples) {
            if (last.tick - sample.tick <= windowTicks) return sample;
        }
        return last;
    }

    long elapsed(long windowTicks) {
        return samples.isEmpty() ? 0 : samples.getLast().tick - start(windowTicks).tick;
    }

    BigInteger delta(long windowTicks) {
        return samples.isEmpty() ? BigInteger.ZERO : balance().subtract(start(windowTicks).litres);
    }

    BigDecimal rate(long windowTicks) {
        long ticks = elapsed(windowTicks);
        return ticks == 0 ? BigDecimal.ZERO
            : new BigDecimal(delta(windowTicks)).divide(BigDecimal.valueOf(ticks), 5, RoundingMode.HALF_UP);
    }

    /** Plot in relative coordinates before converting to float so that a one-litre change is always visible. */
    void plot(BiConsumer<Float, Float> point) {
        if (samples.isEmpty()) return;
        long end = samples.getLast().tick;
        BigInteger range = maximum.subtract(minimum);
        for (Sample sample : samples) {
            long age = end - sample.tick;
            if (age > RECENT) continue;
            float height = range.signum() == 0 ? 0.5f
                : sample.litres.subtract(minimum)
                    .shiftLeft(16)
                    .divide(range)
                    .intValue() / 65536f;
            point.accept(1f - (float) age / RECENT, height);
        }
    }

    private static final class Sample {

        final long tick;
        final BigInteger litres;

        Sample(long tick, BigInteger litres) {
            this.tick = tick;
            this.litres = litres;
        }
    }
}
