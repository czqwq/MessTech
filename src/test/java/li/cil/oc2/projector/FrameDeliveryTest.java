/* SPDX-License-Identifier: MIT */

package li.cil.oc2.projector;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import org.junit.Test;

public class FrameDeliveryTest {

    @Test
    public void aNewViewerReceivesTheWholeImageWhileExistingViewersOnlyNeedChanges() {
        int[] old = new int[Framebuffer.BAND_COUNT];
        Arrays.fill(old, 1);
        FrameDelivery current = new FrameDelivery(old);
        FrameDelivery joining = new FrameDelivery(new int[Framebuffer.BAND_COUNT]);
        int[] frame = old.clone();
        frame[7]++;
        assertEquals(7, current.next(frame, 10));
        assertTrue(current.lastInBatch());
        assertTrue(current.offered(frame));
        for (int i = 0; i < frame.length; i++) {
            assertFalse(joining.offered(frame));
            assertEquals(i, joining.next(frame, i + 10));
            assertEquals(i == frame.length - 1, joining.lastInBatch());
            assertEquals(-1, current.next(frame, i + 10));
        }
        assertTrue(joining.offered(frame));
        int[] next = frame.clone();
        next[15]++;
        assertFalse(current.offered(next));
        assertFalse(joining.offered(next));
        assertEquals(15, joining.next(next, 40));
        assertEquals(15, current.next(next, 40));
    }

    @Test
    public void aStaleWatchCannotRestartAnInFlightFrameButMissingBandsAreRetried() {
        int[] seen = new int[Framebuffer.BAND_COUNT];
        FrameDelivery delivery = new FrameDelivery(seen);
        int[] frame = new int[Framebuffer.BAND_COUNT];
        Arrays.fill(frame, 1);
        for (int i = 0; i < frame.length; i++) {
            if (i == 16) delivery.acknowledge(seen, 26);
            assertEquals(i, delivery.next(frame, i + 10));
        }
        assertTrue(delivery.offered(frame));
        assertEquals(-1, delivery.next(frame, 41));
        Arrays.fill(seen, 1);
        seen[8] = 0;
        delivery.acknowledge(seen, 60);
        assertEquals(8, delivery.next(frame, 60));
        assertTrue(delivery.lastInBatch());
        assertEquals(-1, delivery.next(frame, 61));
    }
}
