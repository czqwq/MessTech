package com.MessTech.common.machine.mega;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.math.BigInteger;

import org.junit.Test;

public class MegaCycleTest {

    @Test
    public void powerThresholdsAndPartialTickFactorsAreExact() {
        assertNull(MegaCycle.plants(29, 1));
        assertNull(MegaCycle.plants(30, 0));
        check(MegaCycle.plants(119, 1), 30, 96, 1);
        check(MegaCycle.plants(120, 1), 120, 24, 1);
        check(MegaCycle.plants(480, 1), 480, 6, 1);
        check(MegaCycle.plants(1920, 2), 1920, 3, 2);
        check(MegaCycle.plants(7680, 8), 7680, 3, 8);
        check(MegaCycle.plants(7680, 7), 1920, 3, 2);
        check(MegaCycle.plants(Long.MAX_VALUE, 1), 480, 6, 1);
    }

    @Test
    public void energyPerOperationNeverChangesEvenForOddDurationsOrVeryHighPower() {
        for (int ticks : new int[] { 1, 2, 3, 19, 20, 55, 76, 96, 400, 1237, Integer.MAX_VALUE }) {
            for (int limit : new int[] { 1, 2, 5, 64, 4097, Integer.MAX_VALUE }) {
                MegaCycle cycle = MegaCycle.plan(Long.MAX_VALUE, 30, ticks, limit);
                assertTrue(cycle.eut > 0 && cycle.ticks > 0);
                assertTrue(cycle.parallel > 0 && cycle.parallel <= limit);
                assertEquals(
                    BigInteger.valueOf(30L * ticks)
                        .multiply(BigInteger.valueOf(cycle.parallel)),
                    BigInteger.valueOf(cycle.eut)
                        .multiply(BigInteger.valueOf(cycle.ticks)));
            }
        }
        check(MegaCycle.plan(Long.MAX_VALUE, Long.MAX_VALUE / 2, 16, 10), Long.MAX_VALUE / 2, 16, 1);
    }

    @Test
    public void eecHonorsNativeTimeIncludingRealBatchAndSlowMobCosts() {
        assertNull(MegaCycle.evolution(7679, 7680, 20, 5));
        assertNull(MegaCycle.evolution(7680, 7680, 20, 4));
        assertNull(MegaCycle.evolution(7680, 7680, 0, 5));
        assertNull(MegaCycle.evolution(7680, 7680, Integer.MAX_VALUE, 5));
        check(MegaCycle.evolution(7680, 7680, 20, 5), 7680, 76, 5);
        check(MegaCycle.evolution(7680, 7680, 16 * 20, 5), 7680, 16 * 76, 5);
        check(MegaCycle.evolution(30720, 7680, 20, 5), 30720, 19, 5);
        check(MegaCycle.evolution(122880, 7680, 20, 19), 30720, 19, 5);
        check(MegaCycle.evolution(122880, 7680, 20, 20), 122880, 19, 20);
        check(MegaCycle.evolution(15360, 15360, 91, 5), 15360, 346, 5);
    }

    @Test
    public void baselinesStaySlightlyAboveTstAtEqualPower() {
        // EcoSphere tier 2 with SPEED and no OUTPUT upgrade, before TST's random drop scaling.
        for (int power = 7680; power <= 125829120; power *= 4) {
            double parallel = power / 30d;
            MegaCycle plant = MegaCycle.plants(power, Integer.MAX_VALUE);
            double cropRate = plant.parallel * (double) MegaCycle.GROWTH_BATCH / plant.ticks;
            assertEquals(100d / 96, cropRate / (parallel / 20), 1e-8);
            MegaCycle mob = MegaCycle.evolution(power, 7680, 20, Integer.MAX_VALUE);
            double mobRate = mob.parallel / (double) mob.ticks;
            double reference = parallel * 15125d / 1024 / (55 * 55) / 20;
            assertEquals(80d / 76, mobRate / reference, 1e-8);
        }
        assertEquals(18, MegaCycle.CIRCUIT_PARALLEL);
    }

    private static void check(MegaCycle cycle, long power, int ticks, int parallel) {
        assertEquals(power, cycle.eut);
        assertEquals(ticks, cycle.ticks);
        assertEquals(parallel, cycle.parallel);
    }
}
