package com.refinedmods.refinedstorage.legacy.external;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;

import org.junit.Test;

public class FluidAccessTest {

    @Test
    public void differentFluidsNeverReserveTheSameEmptyTank() {
        assertFalse(reserve(new Integer[] { 4000 }, 1000L, 1000L));
        assertTrue(reserve(new Integer[] { 4000, 1000 }, 1000L, 4000L));
        assertTrue(reserve(new Integer[] { 2000, 1000, 2000 }, 3000L, 1000L));
        assertTrue(reserve(new Integer[] { 4000, 3000, 3000 }, 6000L, 4000L));
        assertFalse(reserve(new Integer[] { 4000, 3000, 3000 }, 6001L, 4000L));
        assertFalse(reserve(new Integer[] { 2000, 2000 }, 3000L, 1000L));
        assertTrue(reserve(new Integer[] { Integer.MAX_VALUE }, (long) Integer.MAX_VALUE, 0L));
        assertTrue(reserve(new Integer[0], 0L, 0L));
    }

    private static boolean reserve(Integer[] tanks, Long... needs) {
        return FluidAccess
            .reserveEmptyTanks(new ArrayList<>(Arrays.asList(tanks)), new ArrayList<>(Arrays.asList(needs)));
    }
}
