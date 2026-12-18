package com.appliedbotania.ae2;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import appeng.api.config.Actionable;

public class ManaNetworkAccessTest {

    @Test
    public void reshuffleLockTakesEffectWithoutAnyInventoryNotification() {
        TestGrid grid = new TestGrid();
        assertEquals(1020, grid.poolBalance(20));
        assertEquals(Integer.MAX_VALUE, grid.poolSpace(20));
        grid.locked = true;
        assertEquals(0, grid.poolBalance(0));
        assertEquals(20, grid.poolBalance(20));
        assertEquals(Integer.MAX_VALUE - 20, grid.poolSpace(20));
        assertEquals(0, grid.extract(100, Actionable.MODULATE));
        assertEquals(1000, grid.stored);
        grid.locked = false;
        assertEquals(1020, grid.poolBalance(20));
        assertEquals(1000, grid.extract(1000, Actionable.MODULATE));
        assertEquals(20, grid.poolBalance(20));
    }

    @Test
    public void fullLocalBufferStillExposesNetworkSpaceWithinBotaniasIntegerLimit() {
        TestGrid grid = new TestGrid();
        assertEquals(1000, grid.poolSpace(Integer.MAX_VALUE));
        assertEquals(Integer.MAX_VALUE - 1000, grid.poolBalance(Integer.MAX_VALUE));
        grid.locked = true;
        assertEquals(Integer.MAX_VALUE, grid.poolBalance(Integer.MAX_VALUE));
        assertEquals(0, grid.poolSpace(Integer.MAX_VALUE));
    }

    // Constructing an AEStack starts the entire AE2/FML registry. Supply only the actual transfer amounts.
    private static final class TestGrid implements ManaPoolStorage {

        boolean locked;
        long stored = 1000;

        @Override
        public long extract(long amount, Actionable mode) {
            long taken = locked ? 0 : Math.min(amount, stored);
            if (mode == Actionable.MODULATE) stored -= taken;
            return taken;
        }

        @Override
        public long insert(long amount, Actionable mode) {
            assertEquals(Actionable.SIMULATE, mode);
            return locked ? 0 : Math.min(amount, 2000 - stored);
        }
    }
}
