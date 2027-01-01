package com.MessTech.common.machine.Base;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import gregtech.api.util.OverclockCalculator;

public class MTProcessingLogicPowerTest {

    private final MTProcessingLogic logic = new MTProcessingLogic();

    @Test
    public void peroxideChargesOneRecipesEnergyAtHalfATick() {
        // Chemical Twister circuit 16 on one UMV hatch with 10,901 K available.
        logic.setOverclock(4, 4);
        OverclockCalculator calculator = new OverclockCalculator().setRecipeEUt(1_966_080)
            .setDuration(32)
            .setEUt(134_217_728)
            .setAmperageOC(true)
            .setHeatOC(true)
            .setHeatDiscount(true)
            .setMachineHeat(10_901)
            .setRecipeHeat(10_800)
            .enablePerfectOC()
            .setParallel(123_123)
            .setCurrentParallel(1)
            .calculate();
        assertEquals(1, calculator.getDuration());
        assertEquals(125_829_120L, calculator.getConsumption());
        assertEquals(62_914_560L, logic.recipePower(1_966_080, 32, calculator));
    }

    @Test
    public void chargesOnlyFilledSubTickParallels() {
        logic.setOverclock(4, 4);
        // Two OC steps at 32 EU/t and 4 ticks can finish up to four recipes per tick.
        for (int actual = 1; actual <= 4; actual++) {
            OverclockCalculator calculator = new OverclockCalculator().setRecipeEUt(32)
                .setDuration(4)
                .setEUt(512)
                .enablePerfectOC()
                .setParallel(1)
                .setCurrentParallel(actual)
                .calculate();
            assertEquals(512, calculator.getConsumption());
            assertEquals(128L * actual, logic.recipePower(32, 4, calculator));
        }
    }

    @Test
    public void preservesHeatSpeedAndEnergyModifiersAndRoundsUpOnce() {
        logic.setOverclock(4, 4)
            .setEuModifier(0.5)
            .setSpeedBonus(0.5);
        OverclockCalculator calculator = new OverclockCalculator().setRecipeEUt(100)
            .setDuration(3)
            .setEUt(8192)
            .enablePerfectOC()
            .setEUtDiscount(0.5)
            .setDurationModifier(0.5)
            .setRecipeHeat(900)
            .setMachineHeat(1800)
            .setHeatDiscount(true)
            .setParallel(2)
            .calculate();
        // ceil(100 * 2 * 0.5 * 0.95 * 3 * 0.5)
        assertEquals(143, logic.recipePower(100, 3, calculator));
    }

    @Test
    public void preservesOrdinaryOverclocksAndUntouchedLongerRuns() {
        OverclockCalculator ordinary = new OverclockCalculator().setRecipeEUt(32)
            .setDuration(2)
            .setEUt(512)
            .calculate();
        assertEquals(512, logic.recipePower(32, 2, ordinary));

        logic.setOverclock(4, 4);
        OverclockCalculator longer = new OverclockCalculator().setRecipeEUt(32)
            .setDuration(32)
            .setEUt(512)
            .enablePerfectOC()
            .calculate();
        assertEquals(2, longer.getDuration());
        assertEquals(512, logic.recipePower(32, 32, longer));
    }
}
