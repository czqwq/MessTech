/* SPDX-License-Identifier: MIT */

package li.cil.oc2.energy;

import static org.junit.Assert.assertEquals;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

public class EnergyTest {

    private static final double EPSILON = 1e-10;

    @Test
    public void cpuScalesWithClockWithoutUnderclockDiscount() {
        assertEquals(10, EnergyMath.cpu(10, 20, 25_000_000));
        assertEquals(2, EnergyMath.cpu(2, 4_000_000, 4_000_000));
        assertEquals(400, EnergyMath.cpu(10, 1_000_000_000, 25_000_000));
        assertEquals(0, EnergyMath.cpu(0, 1_000_000_000, 25_000_000));
        assertEquals(Integer.MAX_VALUE, EnergyMath.cpu(Integer.MAX_VALUE, 1_000_000_000, 20));
    }

    @Test
    public void storageRoundsPerDeviceAndBusRoundsOnlyOnce() {
        int cpu = EnergyMath.round(EnergyMath.cpu(10, 25_000_000, 25_000_000) * 0.5);
        int ram = EnergyMath.storage(2 * 1024 * 1024, 0.5);
        int disk = EnergyMath.storage(8 * 1024 * 1024, 1.0);
        int floppy = EnergyMath.storage(512 * 1024, 1.0);
        assertEquals(5, cpu);
        assertEquals(1, ram);
        assertEquals(8, disk);
        assertEquals(1, floppy);
        assertEquals(16, EnergyMath.total(cpu + ram + disk + floppy + 0.1 * 3 + 0.5));
        assertEquals(Integer.MAX_VALUE, EnergyMath.total(Integer.MAX_VALUE + 0.1));
    }

    @Test
    public void successiveEuPacketsKeepFractionalRfEvenAcrossSave() {
        AtomicInteger stored = new AtomicInteger();
        IndustrialInput input = new IndustrialInput(0);
        for (int i = 0; i < 5; i++) {
            double unused = input.inject(1, 2000 - stored.get(), 360, amount -> {
                stored.addAndGet(amount);
                return amount;
            });
            assertEquals(0, unused, EPSILON);
            input = new IndustrialInput(input.fraction());
        }
        assertEquals(18, stored.get());
        assertEquals(0, input.fraction(), EPSILON);
    }

    @Test
    public void demandAndUnusedEuAccountForEarlierPackets() {
        IndustrialInput input = new IndustrialInput(0.5);
        assertEquals(2.5 / 3.6, input.demand(3, 360), EPSILON);
        double unused = input.inject(10, 3, 360, amount -> {
            assertEquals(3, amount);
            return amount;
        });
        assertEquals(10 - 2.5 / 3.6, unused, EPSILON);
        assertEquals(0, input.fraction(), EPSILON);
        assertEquals(0, input.demand(0, 360), EPSILON);
    }

    @Test
    public void rejectedPacketsAndInvalidRatiosCannotCreateEnergy() {
        IndustrialInput input = new IndustrialInput(0.75);
        assertEquals(10, input.inject(10, 100, 360, amount -> 0), EPSILON);
        assertEquals(10, input.inject(10, 100, 0, amount -> amount), EPSILON);
        assertEquals(10, input.inject(10, 0, 360, amount -> amount), EPSILON);
        assertEquals(0.75, input.fraction(), EPSILON);
        assertEquals(2 - 2.25 / 3.6, input.inject(2, 100, 360, amount -> 3), EPSILON);
        assertEquals(0, input.fraction(), EPSILON);
        assertEquals(0, new IndustrialInput(Double.NaN).fraction(), EPSILON);
        assertEquals(0, new IndustrialInput(1.5).fraction(), EPSILON);
    }

    @Test
    public void packetsWhoseRefundWouldEqualTheOfferCannotChargeTheBuffer() {
        IndustrialInput input = new IndustrialInput(0.75);
        for (double packet : new double[] { Double.MAX_VALUE, Double.POSITIVE_INFINITY, Double.NaN }) {
            double unused = input
                .inject(packet, 1, 360, amount -> { throw new AssertionError("Invalid packet reached the receiver"); });
            assertEquals(packet, unused, 0);
            assertEquals(0.75, input.fraction(), EPSILON);
        }
    }

    @Test
    public void itemChargingUsesTheReverseRateAndRespectsItsRfOffer() {
        assertEquals(2500, EnergyMath.chargeCost(500, 20, 2500));
        assertEquals(5, EnergyMath.chargeCost(1, 20, 2500));
        assertEquals(1, EnergyMath.chargeCost(0.1, 20, 2500));
        assertEquals(0, EnergyMath.chargeCost(1, 0, 2500));
        assertEquals(0, EnergyMath.chargeCost(Double.NaN, 20, 2500));
        assertEquals(3, EnergyMath.chargeCost(1, 20, 3));
    }

    @Test
    public void openComputersReportsUnusedPowerInsteadOfConsumedPower() {
        assertEquals(0, EnergyMath.fromSurplus(2500, 0.1, 250));
        assertEquals(2500, EnergyMath.fromSurplus(2500, 0.1, 0));
        assertEquals(3, EnergyMath.fromSurplus(2500, 0.1, 249.7));
        assertEquals(1, EnergyMath.fromSurplus(2500, 0.1, 249.99));
        assertEquals(0, EnergyMath.fromSurplus(2500, 0, 0));
        assertEquals(0, EnergyMath.fromSurplus(2500, Double.POSITIVE_INFINITY, 0));
        assertEquals(0, EnergyMath.fromSurplus(2500, 0.1, Double.NaN));
    }
}
