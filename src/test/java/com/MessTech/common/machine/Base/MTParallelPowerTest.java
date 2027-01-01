package com.MessTech.common.machine.Base;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import gregtech.api.util.OverclockCalculator;

public class MTParallelPowerTest {

    @Test
    public void roundsFractionalThroughputAfterMultiplyingByParallel() {
        OverclockCalculator calculator = new MTParallelPower().setRecipeEUt(32)
            .setDuration(3)
            .setEUt(12_800)
            .setAmperageOC(true)
            .enablePerfectOC();
        assertEquals(133, MTParallelPower.parallelLimit(calculator, 100));
        assertEquals(0, calculator.getCurrentParallel());
        calculator.setCurrentParallel(1)
            .calculate();
        assertEquals(1, calculator.getCurrentParallel());
        assertEquals(4, calculator.getPerformedOverclocks());
        assertEquals(8_192, calculator.getConsumption());
    }

    @Test
    public void respectsPowerLimitEvenWhenVoltageAllowsExtraSteps() {
        OverclockCalculator calculator = new MTParallelPower().setRecipeEUt(32)
            .setDuration(3)
            .setEUt(3_200)
            .enablePerfectOC();
        assertEquals(100, MTParallelPower.parallelLimit(calculator, 100));
        assertEquals(
            0,
            calculator.calculate()
                .getPerformedOverclocks());
    }

    @Test
    public void combinesHeatAndNormalStepsWithDurationAndPowerModifiers() {
        OverclockCalculator calculator = new MTParallelPower().setRecipeEUt(100)
            .setDuration(12)
            .setDurationModifier(0.5)
            .setEUt(144_400)
            .setHeatOC(true)
            .setMachineHeat(2_700)
            .setRecipeHeat(900)
            .setHeatDiscount(true)
            .setAmperageOC(true);
        // 6 ticks / 4 (heat) / 2 (regular) = 0.75 tick per lane.
        assertEquals(133, MTParallelPower.parallelLimit(calculator, 100));
        assertEquals(
            2,
            calculator.calculate()
                .getPerformedOverclocks());
    }

    @Test
    public void speedAloneCanReachSubTickWhileDisabledOverclocksKeepTheirCap() {
        OverclockCalculator calculator = new MTParallelPower().setRecipeEUt(32)
            .setDuration(1)
            .setDurationModifier(0.75)
            .setEUt(3_200)
            .setAmperageOC(true);
        assertEquals(133, MTParallelPower.parallelLimit(calculator, 100));
        assertTrue(MTParallelPower.isSpeedSubTick(calculator));
        calculator.setNoOverclock(true);
        assertFalse(MTParallelPower.isSpeedSubTick(calculator));
        assertEquals(100, MTParallelPower.parallelLimit(calculator, 100));
        assertEquals(100, MTParallelPower.parallelLimit(OverclockCalculator.ofNoOverclock(32, 1), 100));
    }

    @Test
    public void overflowingPowerSupplySaturatesDuringBothProbeAndCalculation() {
        OverclockCalculator calculator = new MTParallelPower().setRecipeEUt(32)
            .setDuration(3)
            .setEUt(1L << 62)
            .setAmperage(4)
            .setAmperageOC(true)
            .setMaxOverclocks(1)
            .enablePerfectOC();
        assertEquals(133, MTParallelPower.parallelLimit(calculator, 100));
        assertEquals(
            12_800,
            calculator.setCurrentParallel(133)
                .calculate()
                .getConsumption());
    }

    @Test
    public void billsPartialFinalTickAtProportionalPowerAndRoundsUpOnce() {
        assertEquals(new MTParallelPower.Bill(9_950, 2), MTParallelPower.bill(10_000, 1, 100, 199, false));
        assertEquals(new MTParallelPower.Bill(84, 4), MTParallelPower.bill(100, 2, 3, 5, false));
        assertEquals(new MTParallelPower.Bill(100, 4), MTParallelPower.bill(100, 2, 3, 6, false));
        assertEquals(new MTParallelPower.Bill(0, 4), MTParallelPower.bill(0, 2, 3, 5, false));
    }

    @Test
    public void handlesLargeIntermediateProductsAndOverflowSentinels() {
        assertEquals(
            new MTParallelPower.Bill(6_917_529_027_641_081_855L, 2),
            MTParallelPower.bill(Long.MAX_VALUE - 1, 1, 2, 3, false));
        assertEquals(
            Integer.MAX_VALUE,
            MTParallelPower.bill(100, Integer.MAX_VALUE - 1, 1, 2, false)
                .ticks());
        assertEquals(
            Integer.MAX_VALUE,
            MTParallelPower.bill(100, Integer.MAX_VALUE - 1, 2, 2, true)
                .ticks());
        assertEquals(
            Long.MAX_VALUE,
            MTParallelPower.bill(Long.MAX_VALUE, 2, 2, 2, true)
                .eut());
    }

    @Test
    public void oneBatchDividesPowerAndStretchesTimeOnce() {
        assertEquals(new MTParallelPower.Bill(34, 12), MTParallelPower.bill(100, 4, 3, 3, true));
    }
}
