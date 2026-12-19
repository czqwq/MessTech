package com.MessTech.common.machine.steam;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MTSteamBoilerMathTest {

    @Test
    public void checksEveryTierThrottleAndOverclock() {
        int[] eut = { 480, 1200, 2400, 4800, 19200 };
        int[] base = { 2880, 7200, 14400, 28800, 115200 };
        int[] rateTwice = { 2, 3, 4, 5, 6 };
        int[] burn = { 1, 3, 4, 5, 6 };
        for (int tier = 0; tier < eut.length; tier++) {
            for (int throttle = 0; throttle <= 25; throttle++) {
                int throttled = Math.max(150, base[tier] - throttle * (tier < 3 ? 150 : 450));
                for (int level = 0; level <= 4; level++) {
                    int litres = MTSteamBoilerMath.steamPerTick(eut[tier], tier >= 3, throttle, level);
                    assertEquals(throttled * rateTwice[level] / 2, litres);
                    assertEquals((long) throttled * burn[level], MTSteamBoilerMath.fuelCost(litres, level));
                }
            }
        }
    }

    @Test
    public void fuelBuysFiveTimesOriginalYieldAndSwitchingSettingsPreservesTheBudget() {
        assertEquals(960_000L, MTSteamBoilerMath.steamBudget(100, 480, 200));
        assertEquals(1_200_000L, MTSteamBoilerMath.steamBudget(100, 1200, 100));
        assertEquals(1_200_000L, MTSteamBoilerMath.steamBudget(100, 2400, 50));
        assertEquals(1_440_000L, MTSteamBoilerMath.steamBudget(100, 4800, 30));
        long remaining = MTSteamBoilerMath.steamBudget(100, 19200, 15);
        assertEquals(2_880_000L, remaining);
        remaining -= MTSteamBoilerMath.fuelCost(115_200, 0);
        remaining -= MTSteamBoilerMath.fuelCost(345_600, 4);
        assertEquals(2_073_600L, remaining);
        assertTrue(MTSteamBoilerMath.steamBudget(Integer.MAX_VALUE, 19200, 15) > Integer.MAX_VALUE);
    }

    @Test
    public void onlyBoilsRegisteredWaterAndDistilledWater() {
        assertTrue(MTSteamBoilerMath.isFeedWater("water"));
        assertTrue(MTSteamBoilerMath.isFeedWater("ic2distilledwater"));
        assertFalse(MTSteamBoilerMath.isFeedWater("saltwater"));
        assertFalse(MTSteamBoilerMath.isFeedWater("steam"));
        assertFalse(MTSteamBoilerMath.isFeedWater("gasoline"));
        assertFalse(MTSteamBoilerMath.isFeedWater(null));
    }

    @Test
    public void limitsSteamByWaterAcrossOrdinaryReservoirAndDebugAmounts() {
        assertEquals(0, MTSteamBoilerMath.waterLimitedSteam(115_200, 0, 0));
        assertEquals(159, MTSteamBoilerMath.waterLimitedSteam(115_200, 0, 159));
        assertEquals(115_041, MTSteamBoilerMath.waterLimitedSteam(115_200, 719, 1));
        assertEquals(720, MTSteamBoilerMath.waterNeeded(115_200, 0));
        assertEquals(115_200, MTSteamBoilerMath.waterLimitedSteam(115_200, 720, 0));
        assertEquals(345_600, MTSteamBoilerMath.waterLimitedSteam(345_600, 2_000_000_000L, 0));
        assertEquals(345_600, MTSteamBoilerMath.waterLimitedSteam(345_600, Integer.MAX_VALUE, 0));
        assertEquals(345_600, MTSteamBoilerMath.waterLimitedSteam(345_600, 2_000_000_000L + Integer.MAX_VALUE, 0));
    }

    @Test
    public void keepsPaidWaterBetweenPartialOutputs() {
        int credit = 0;
        long water = 0;
        long steam = 0;
        for (int i = 0; i < 10_000; i++) {
            int produced = i % 2 == 0 ? 345_600 : i % 161;
            steam += produced;
            water += MTSteamBoilerMath.waterNeeded(produced, credit);
            credit = MTSteamBoilerMath.waterCreditAfter(produced, credit);
            assertTrue(credit >= 0 && credit < 160);
            assertEquals(steam + credit, water * 160);
        }
    }
}
