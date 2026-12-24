package com.MessTech.common.machine.omega;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.function.UnaryOperator;

import org.junit.Test;

public class OmegaOutputTest {

    @Test
    public void oversizedSavedBatchOnlyRetriesUndeliveredFuel() {
        Integer[] batch = { 4_096_000 };
        UnaryOperator<Integer> emptyUvHatch = amount -> Math.max(0, amount - 2_048_000);
        assertFalse(OmegaOutput.deliver(batch, Integer::intValue, emptyUvHatch));
        assertEquals(2_048_000, batch[0].intValue());

        assertFalse(OmegaOutput.deliver(batch, Integer::intValue, UnaryOperator.identity()));
        assertEquals(2_048_000, batch[0].intValue());
        Integer[] restored = batch.clone();
        assertTrue(OmegaOutput.deliver(restored, Integer::intValue, emptyUvHatch));
        assertNull(restored[0]);
    }

    @Test
    public void blockedStackDoesNotDelayOrRepeatOtherOutputs() {
        Integer[] batch = { 20, null, 30 };
        assertFalse(OmegaOutput.deliver(batch, Integer::intValue, amount -> amount == 20 ? amount : 0));
        assertArrayEquals(new Integer[] { 20, null, null }, batch);
        assertTrue(OmegaOutput.deliver(batch, Integer::intValue, amount -> {
            assertEquals(20, amount.intValue());
            return 0;
        }));
        assertArrayEquals(new Integer[3], batch);
    }

    @Test
    public void emptyRollCompletesWithoutOpeningAnOutputTransaction() {
        UnaryOperator<Integer> unexpected = amount -> { throw new AssertionError("Nothing to deliver"); };
        assertTrue(OmegaOutput.deliver(null, Integer::intValue, unexpected));
        assertTrue(OmegaOutput.deliver(new Integer[0], Integer::intValue, unexpected));
        assertTrue(OmegaOutput.deliver(new Integer[] { null, 0 }, Integer::intValue, unexpected));
    }
}
