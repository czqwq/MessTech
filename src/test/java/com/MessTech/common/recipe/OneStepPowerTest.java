package com.MessTech.common.recipe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class OneStepPowerTest {

    // GT5U 5.09.54.264 TierEU.RECIPE_MAX, without starting the mod registry in a unit test.
    private static final long MAX_TIER = (Integer.MAX_VALUE - 7L) * 30 / 32;

    @Test
    public void keepsNativeCostsUnchanged() {
        OneStepPower power = new OneStepPower(123, Integer.MAX_VALUE, MAX_TIER);
        assertEquals(123, power.ticks);
        assertEquals(Integer.MAX_VALUE, power.eut);
    }

    @Test
    public void keepsBothMaxTierBatchesForPlanckBoards() {
        OneStepPower power = new OneStepPower(400, 2 * MAX_TIER, MAX_TIER);
        assertEquals(800, power.ticks);
        assertEquals(MAX_TIER, power.eut);
    }

    @Test
    public void roundsUpWithoutLosingNominalEnergy() {
        long peak = 8 * 503_316_480L;
        long total = 12345 * peak;
        OneStepPower power = new OneStepPower(12345, peak, MAX_TIER);
        assertTrue(power.eut <= MAX_TIER);
        long billed = (long) power.ticks * power.eut;
        assertTrue(billed >= total);
        assertTrue(billed - total < power.ticks);
    }

    @Test
    public void rejectsUnrepresentableTotals() {
        assertThrows(ArithmeticException.class, () -> new OneStepPower(Integer.MAX_VALUE, 2 * MAX_TIER, MAX_TIER));
        assertThrows(ArithmeticException.class, () -> new OneStepPower(2, Long.MAX_VALUE, MAX_TIER));
    }
}
