/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.TimeUnit;

import org.junit.Test;

import li.cil.oc2.inet.l2.LinkLocalLayer;
import li.cil.oc2.inet.l4.SessionLimits;
import li.cil.oc2.inet.l4.TokenBucket;

public class FrameBudgetTest {

    @Test
    public void gatesWholeFramesAndChargesOnlyOnSuccess() {
        int frame = LinkLocalLayer.FRAME_SIZE;
        FrameBudget local = new FrameBudget(frame, 0);
        FrameBudget shared = new FrameBudget(frame * 2, 0);
        FrameBudget other = new FrameBudget(frame, 0);
        assertFalse(local.take(shared, frame + 1, 0));
        assertTrue(local.take(shared, frame, 0));
        assertFalse(other.take(shared, frame, 0));
        long half = TimeUnit.MILLISECONDS.toNanos(500);
        assertFalse(local.take(shared, frame, half));
        assertTrue(other.take(shared, frame, half));
        assertFalse(local.take(shared, frame, 0));
        assertTrue(local.take(shared, frame, 2 * half));
    }

    @Test
    public void zeroCostFramesCannotConsumeWorkerTime() {
        FrameBudget local = new FrameBudget(1000, 0);
        FrameBudget shared = new FrameBudget(1000, 0);
        assertFalse(local.take(shared, 0, 0));
        for (int i = 0; i < LinkLocalLayer.FRAME_SIZE / 42; ++i) {
            assertTrue(local.take(shared, LinkLocalLayer.FRAME_HEADER_SIZE, 0));
        }
        assertFalse(local.take(shared, LinkLocalLayer.FRAME_HEADER_SIZE, 0));
    }

    @Test
    public void sessionQuotaIsSharedAcrossGateways() {
        SessionLimits limits = new SessionLimits(16, 4);
        assertTrue(limits.tryAcquire(0, 2));
        assertTrue(limits.tryAcquire(1, 2));
        assertFalse(limits.tryAcquire(2, 2));
        assertTrue(limits.tryAcquire(0, 2));
        assertTrue(limits.tryAcquire(1, 2));
        assertFalse(limits.tryAcquire(0, 3));
        limits.release();
        assertTrue(limits.tryAcquire(0, 3));
        TokenBucket rate = new TokenBucket(1, 4);
        long now = System.nanoTime();
        assertTrue(rate.tryAcquire(now));
        assertFalse(rate.tryAcquire(now));
        assertTrue(rate.tryAcquire(now + TimeUnit.MILLISECONDS.toNanos(250)));
    }

    @Test
    public void boundedAdapterCannotQueueMoreAfterStop() {
        InternetConnection connection = new InternetConnection("test", 0xC0A800FE, 65536);
        assertFalse(connection.canAccept(new byte[13]));
        assertFalse(connection.canAccept(new byte[1515]));
        byte[] frame = new byte[42];
        assertTrue(connection.canAccept(frame));
        for (int i = 0; i < 64; ++i) connection.offer(frame);
        assertFalse(connection.canAccept(frame));
        connection.shutdown();
        assertTrue(connection.isStopped());
        assertFalse(connection.canAccept(frame));
    }
}
