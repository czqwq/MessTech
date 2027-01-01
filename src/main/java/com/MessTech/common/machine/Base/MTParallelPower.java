package com.MessTech.common.machine.Base;

import java.math.BigInteger;

import gregtech.api.util.GTUtility;
import gregtech.api.util.OverclockCalculator;

/** Keep GT's overclock rules while retaining fractional ticks for parallel capacity and batch billing. */
final class MTParallelPower extends OverclockCalculator {

    static int parallelLimit(OverclockCalculator calculator, int originalMaxParallel) {
        calculator.setParallel(originalMaxParallel);
        if (originalMaxParallel <= 0) return 0;
        if (calculator.hasDurationUnderOneTickSupplier()) {
            return lanes(originalMaxParallel, calculator.getDurationUnderOneTickSupplier());
        }
        // External calculators (e.g. wireless DTPF) own their overclock rules.
        if (!(calculator instanceof MTParallelPower mt)) {
            return (int) (originalMaxParallel * calculator.calculateMultiplierUnderOneTick());
        }
        if (mt.noOverclock) return originalMaxParallel;
        return lanes(originalMaxParallel, mt.fractionalDuration());
    }

    private static int lanes(int parallel, double ticks) {
        // Round only after multiplying by the lane count. 100 lanes at 3/4 tick can finish 133 recipes.
        return ticks > 0 && ticks < 1 ? (int) (parallel / ticks) : parallel;
    }

    static boolean isSpeedSubTick(OverclockCalculator calculator) {
        return calculator instanceof MTParallelPower mt && !mt.noOverclock
            && !mt.hasDurationUnderOneTickSupplier()
            && mt.duration * mt.durationModifier < 1;
    }

    private double fractionalDuration() {
        // Probe GT's actual OC count, including both voltage and power limits. Leave calculate() available
        // for the final input count and restore all result fields so the probe cannot fill unused lanes.
        int previousParallel = currentParallel;
        int previousOverclocks = overclocks;
        int previousDuration = calculatedDuration;
        long previousConsumption = calculatedConsumption;
        try {
            calculateOverclock();
            int heatSteps = heatOC && !laserOC
                ? Math.min(overclocks, Math.max(0, machineHeat - recipeHeat) / HEAT_OVERCLOCK_THRESHOLD)
                : 0;
            return duration * durationModifier
                / GTUtility.powInt(durationDecreasePerHeatOC, heatSteps)
                / GTUtility.powInt(durationDecreasePerOC, overclocks - heatSteps);
        } finally {
            currentParallel = previousParallel;
            overclocks = previousOverclocks;
            calculatedDuration = previousDuration;
            calculatedConsumption = previousConsumption;
        }
    }

    @Override
    protected void calculateOverclock() {
        // GT multiplies two longs before converting to double. Saturate the product, preserving the original
        // voltage tier restriction for machines that cannot use extra amperage for overclocking.
        long amps = amperageOC ? machineAmperage : Math.min(machineAmperage, parallel);
        if (amps <= 0 || machineVoltage <= Long.MAX_VALUE / amps) {
            super.calculateOverclock();
            return;
        }
        long voltage = machineVoltage;
        long amperage = machineAmperage;
        int limit = maxOverclocks;
        try {
            if (!amperageOC) {
                int voltageTier = (int) Math.max(GTUtility.log4ceil(voltage / 8), 1);
                int recipeTier = (int) Math.max(GTUtility.log4ceil(recipeEUt / 8), 1);
                maxOverclocks = Math.min(limit, Math.max(0, voltageTier - recipeTier));
            }
            machineVoltage = Long.MAX_VALUE;
            machineAmperage = 1;
            super.calculateOverclock();
        } finally {
            machineVoltage = voltage;
            machineAmperage = amperage;
            maxOverclocks = limit;
        }
    }

    record Bill(long eut, int ticks) {}

    static Bill bill(long power, int ticks, int firstParallel, int totalParallel, boolean oneBatch) {
        if (power < 0 || power == Long.MAX_VALUE) return new Bill(Long.MAX_VALUE, ticks);
        if (ticks <= 0 || firstParallel <= 0 || totalParallel < firstParallel) {
            return new Bill(power, Integer.MAX_VALUE);
        }
        long work = (long) ticks * totalParallel;
        if (oneBatch) return new Bill(ceilDiv(power, totalParallel), (int) Math.min(work, Integer.MAX_VALUE));

        long finalTicks = ceilDiv(work, firstParallel);
        if (finalTicks >= Integer.MAX_VALUE) return new Bill(power, Integer.MAX_VALUE);
        long capacity = finalTicks * firstParallel;
        // A partially filled final tick extends the run. Spread its cost over the whole run at a constant EU/t.
        if (capacity == work) return new Bill(power, (int) finalTicks);
        long eut = power <= Long.MAX_VALUE / work ? ceilDiv(power * work, capacity)
            : BigInteger.valueOf(power)
                .multiply(BigInteger.valueOf(work))
                .add(BigInteger.valueOf(capacity - 1))
                .divide(BigInteger.valueOf(capacity))
                .longValueExact();
        return new Bill(eut, (int) finalTicks);
    }

    private static long ceilDiv(long value, long divisor) {
        return value / divisor + (value % divisor == 0 ? 0 : 1);
    }
}
