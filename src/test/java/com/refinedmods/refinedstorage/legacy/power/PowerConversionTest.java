package com.refinedmods.refinedstorage.legacy.power;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PowerConversionTest {

    private static final double EPSILON = 1e-10;

    @Test
    public void repeatedSmallEuPacketsSurviveWholeAndFractionSplit() {
        long rf = 0;
        double fraction = 0;
        for (int i = 0; i < 10; i++) {
            PowerConversion.Transfer step = PowerConversion.packet(1, rf + fraction, 10, 10);
            assertEquals(0, step.remainder(1), EPSILON);
            rf = (long) step.stored();
            fraction = PowerConversion.fraction(step.stored() - rf);
        }
        assertEquals(1, rf);
        assertEquals(0, fraction, 0);
    }

    @Test
    public void mixedRfAndEuCannotOverfillOrRefundEarlierInput() {
        PowerConversion.Transfer first = PowerConversion.packet(1, 0, 10, 360);
        assertEquals(3.6, first.stored(), EPSILON);
        int accepted = PowerConversion.receiveRF(10, first.stored(), 10);
        assertEquals(6, accepted);
        assertEquals(0, PowerConversion.receiveRF(1, first.stored() + accepted, 10));
        PowerConversion.Transfer last = PowerConversion.packet(32, first.stored() + accepted, 10, 360);
        assertEquals(10, last.stored(), EPSILON);
        assertEquals(32 - 0.4 / 3.6, last.remainder(32), EPSILON);
        assertEquals(
            0,
            PowerConversion.packet(32, last.stored(), 10, 360)
                .accepted(),
            0);
    }

    @Test
    public void itemManagerSupportsIc2QueriesAndGtIntegerDebits() {
        PowerConversion.Transfer fill = PowerConversion.chargeItem(Double.POSITIVE_INFINITY, 0, 1000, 360);
        assertEquals(1000, fill.stored(), 0);
        assertEquals(1000 / 3.6, fill.accepted(), EPSILON);
        PowerConversion.Transfer small = PowerConversion.chargeItem(0.25, 0, 1000, 360);
        assertEquals(0.25, small.accepted(), EPSILON);
        assertEquals(0.9, small.stored(), EPSILON);
        PowerConversion.Transfer gt = PowerConversion.chargeItem(32, 999, 1000, 360);
        assertEquals(1, gt.accepted(), 0);
        assertEquals(1000, gt.stored(), 0);
        assertEquals(
            0,
            PowerConversion.chargeItem(32, gt.stored(), 1000, 360)
                .accepted(),
            0);
        assertEquals(
            0,
            PowerConversion.discharge(fill.accepted(), fill.stored(), 360)
                .stored(),
            EPSILON);
    }

    @Test
    public void invalidPacketsAndUnrepresentableRefundsDoNotRegisterAnyCredit() {
        for (double offered : new double[] { -5, 0, Double.NaN, Double.POSITIVE_INFINITY, Double.MAX_VALUE }) {
            PowerConversion.Transfer rejected = PowerConversion.packet(offered, 99.9, 100, 360);
            assertEquals(0, rejected.accepted(), 0);
            assertEquals(99.9, rejected.stored(), 0);
        }
        assertEquals(
            0,
            PowerConversion.packet(32, 8, 10, 0)
                .accepted(),
            0);
        assertEquals(0, PowerConversion.receiveRF(Integer.MIN_VALUE, 0, 100));
        assertEquals(0, PowerConversion.receiveRF(1, 100, 100));
        assertEquals(Integer.MAX_VALUE, PowerConversion.receiveRF(Integer.MAX_VALUE, 0, Integer.MAX_VALUE));
        assertEquals(0, PowerConversion.fraction(Double.NaN), 0);
        assertEquals(0, PowerConversion.fraction(1), 0);
        assertEquals(0, PowerConversion.fraction(-0.2), 0);
    }

    @Test
    public void packetAcceptanceIsConservativeAcrossConfiguredRatesAndLimits() {
        for (int ratio : new int[] { 1, 100, 360, 400, Integer.MAX_VALUE }) {
            for (double amount : new double[] { 0.25, 1, 32, 512, Integer.MAX_VALUE }) {
                PowerConversion.Transfer step = PowerConversion.packet(amount, 4.25, 1000, ratio);
                assertTrue(step.accepted() >= 0 && step.accepted() <= amount);
                assertTrue(step.stored() >= 4.25 && step.stored() <= 1000);
                assertEquals(step.stored(), 4.25 + step.accepted() * ratio / 100, EPSILON);
            }
        }
    }

    @Test
    public void controllerUsesTheFourUpstreamChargeBands() {
        assertEquals(0, PowerConversion.level(9, 1000));
        assertEquals(1, PowerConversion.level(10, 1000));
        assertEquals(1, PowerConversion.level(299, 1000));
        assertEquals(2, PowerConversion.level(300, 1000));
        assertEquals(2, PowerConversion.level(399, 1000));
        assertEquals(3, PowerConversion.level(400, 1000));
        assertEquals(3, PowerConversion.level(Long.MAX_VALUE, Long.MAX_VALUE));
        assertEquals(0, PowerConversion.level(0, 0));
    }
}
