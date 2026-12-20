package com.MessTech.common.items;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.Random;

import org.junit.Test;

public class NanoScaleMatrixTest {

    @Test
    public void exactlyHalfOfAllRollsChooseEachWholeStack() {
        CountingRandom rolls = new CountingRandom();
        Object main = new Object();
        Object rework = new Object();
        int successes = 0;
        int failures = 0;
        for (int i = 0; i < 10000; i++) {
            Object result = MTNACComponentItems.chooseMatrixOutput(main, rework, 5000, rolls);
            assertSame(i < 5000 ? main : rework, result);
            if (result == main) successes++;
            if (result == rework) failures++;
        }
        assertEquals(5000, successes);
        assertEquals(5000, failures);
        assertEquals(10000, rolls.calls);
    }

    @Test
    public void otherComponentsNeverRoll() {
        CountingRandom rolls = new CountingRandom();
        assertSame("ordinary", MTNACComponentItems.chooseMatrixOutput("ordinary", null, 0, rolls));
        assertEquals(0, rolls.calls);
    }

    private static final class CountingRandom extends Random {

        private int calls;

        @Override
        public int nextInt(int bound) {
            assertEquals(10000, bound);
            return calls++;
        }
    }
}
