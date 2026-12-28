package com.MessTech.common.machine.tardis;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;

/** EOH circuit selection. Each step costs four times the entire batch energy and quarters the duration. */
record TardisCycle(int parallel, int overclock, int ticks, long plasma, BigInteger energy) {

    static final int BASE = 128;
    static final int ARRAY_LIMIT = 8637;
    static final int MAX_OVERCLOCK = 24;
    private static final BigInteger PLASMA_DIVISOR = BigInteger.valueOf(10_000_000L);
    private static final MathContext DISPLAY = new MathContext(3, RoundingMode.HALF_UP);

    String displayEnergy() {
        BigDecimal rounded = new BigDecimal(energy, DISPLAY).stripTrailingZeros();
        int exponent = rounded.precision() - rounded.scale() - 1;
        return rounded.movePointLeft(exponent)
            .toPlainString() + "e"
            + exponent;
    }

    TardisCycle {
        if (parallel < BASE || parallel > parallelFor(ARRAY_LIMIT)
            || overclock < 0
            || overclock > MAX_OVERCLOCK
            || ticks <= 0
            || plasma <= 0
            || energy.signum() <= 0) {
            throw new IllegalArgumentException("Invalid TARDIS batch");
        }
    }

    static int parallelFor(int arrays) {
        if (arrays <= 0) return BASE;
        int exponent = (int) Math.floor(Math.log(8.0 * Math.min(arrays, ARRAY_LIMIT)) / Math.log(1.7));
        return BASE + (1 << exponent);
    }

    static TardisCycle plan(int arrays, int circuit, long recipeTicks, long helium, long startup) {
        if (recipeTicks <= 0 || helium <= 0 || startup <= 0) throw new IllegalArgumentException("Invalid EOH recipe");
        int parallel = parallelFor(arrays);
        int oc = Math.max(0, Math.min(MAX_OVERCLOCK, circuit));
        int duration = Math.toIntExact(1 + ((recipeTicks - 1) >> (2 * oc)));
        BigInteger count = BigInteger.valueOf(parallel);
        // EOH parallel mode requires 12.4 L per million L of the listed helium amount. Round up once per batch.
        long plasma = BigInteger.valueOf(helium)
            .multiply(BigInteger.valueOf(124L * parallel))
            .add(PLASMA_DIVISOR.subtract(BigInteger.ONE))
            .divide(PLASMA_DIVISOR)
            .longValueExact();
        BigInteger debit = count.multiply(BigInteger.valueOf(startup))
            .shiftLeft(2 * oc);
        return new TardisCycle(parallel, oc, duration, plasma, debit);
    }

    static long failureSpacetime(int basisPoints, int tier, int failed) {
        if (tier < 0 || tier > 9 || basisPoints < 0 || basisPoints > 10_000 || failed < 0) {
            throw new IllegalArgumentException("Invalid EOH failure parameters");
        }
        // MTEEyeOfHarmony.outputFailedChance: chance * 14,400 L * 2^(rocket tier + 1) per failure.
        return Math.multiplyExact((14_400L << (tier + 1)) * basisPoints, failed) / 10_000;
    }
}
