package com.MessTech.common.machine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

public class NanoScaleOutputTest {

    @Test
    public void largerThanCapacityRetriesOnlyTheRemainder() {
        AtomicInteger commits = new AtomicInteger();
        AtomicInteger[] batch = { new AtomicInteger(128) };
        assertFalse(NanoScaleOutput.deliver(batch, AtomicInteger::get, s -> {
            int moved = Math.min(64, s.get());
            s.addAndGet(-moved);
            return moved;
        }, commits::incrementAndGet));
        assertEquals(64, batch[0].get());
        assertEquals(1, commits.get());
        assertFalse(NanoScaleOutput.deliver(batch, AtomicInteger::get, s -> 0, commits::incrementAndGet));
        assertEquals(1, commits.get());
        AtomicInteger[] restored = { new AtomicInteger(batch[0].get()) };
        assertTrue(
            NanoScaleOutput.deliver(restored, AtomicInteger::get, s -> s.getAndSet(0), commits::incrementAndGet));
        assertEquals(0, restored[0].get());
        assertEquals(2, commits.get());
    }

    @Test
    public void blockedFirstStackDoesNotHoldBackLaterOutputsOrResendThem() {
        AtomicInteger commits = new AtomicInteger();
        AtomicInteger[] stacks = { new AtomicInteger(20), null, new AtomicInteger(30), new AtomicInteger() };
        assertFalse(
            NanoScaleOutput.deliver(
                stacks,
                AtomicInteger::get,
                s -> s == stacks[0] ? 0 : s.getAndSet(0),
                commits::incrementAndGet));
        assertEquals(20, stacks[0].get());
        assertEquals(0, stacks[2].get());
        assertTrue(NanoScaleOutput.deliver(stacks, AtomicInteger::get, s -> {
            assertEquals(20, s.get());
            return s.getAndSet(0);
        }, commits::incrementAndGet));
        assertTrue(
            NanoScaleOutput.deliver(
                stacks,
                AtomicInteger::get,
                s -> { throw new AssertionError("Already delivered"); },
                commits::incrementAndGet));
        assertEquals(2, commits.get());
    }
}
