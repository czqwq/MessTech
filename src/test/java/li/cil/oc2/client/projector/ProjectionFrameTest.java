/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.projector;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import org.junit.Test;

import li.cil.oc2.projector.Framebuffer;

public class ProjectionFrameTest {

    private static int[] image(int revision) {
        int[] revisions = new int[Framebuffer.BAND_COUNT];
        Arrays.fill(revisions, revision);
        return revisions;
    }

    private static ProjectionFrame initial(int revision, byte[] raw) {
        ProjectionFrame frame = new ProjectionFrame();
        for (int i = Framebuffer.BAND_COUNT - 1; i >= 0; i--) {
            frame.accept(i, revision, raw, true, i == 0 ? image(revision) : null, 0);
        }
        return frame;
    }

    @Test
    public void outOfOrderCommitOnlyPublishesAfterAllChangedBandsArrive() {
        byte[] old = new byte[Framebuffer.BAND_SIZE];
        byte[] next = new byte[Framebuffer.BAND_SIZE];
        ProjectionFrame frame = initial(1, old);
        assertTrue(frame.framed());
        int[] revisions = image(1);
        revisions[9] = revisions[15] = 2;
        frame.accept(15, 2, next, true, revisions, 5);
        assertEquals(2, frame.acknowledgement(5)[15]);
        assertSame(old, frame.pending[15]);
        frame.accept(9, 2, new byte[] { 1, 2 }, true, null, 6);
        assertEquals(1, frame.acknowledgement(6)[9]);
        assertSame(old, frame.pending[15]);
        frame.accept(9, 2, next, true, null, 7);
        for (int i = 0; i < frame.pending.length; i++) {
            assertSame(i == 9 || i == 15 ? next : old, frame.pending[i]);
        }
    }

    @Test
    public void staleCommitCannotPublishNewerPartialImageAndMissingCommitCanBeRepaired() {
        byte[] raw = new byte[Framebuffer.BAND_SIZE];
        ProjectionFrame frame = initial(1, raw);
        Arrays.fill(frame.pending, null);
        frame.accept(3, 2, raw, true, null, 10);
        frame.accept(5, 1, raw, true, image(1), 11);
        assertNull(frame.pending[3]);
        assertEquals(2, frame.acknowledgement(40)[3]);
        assertEquals(0, frame.acknowledgement(51)[3]);
        int[] next = image(1);
        next[3] = 2;
        frame.accept(3, 2, raw, true, next, 53);
        assertSame(raw, frame.pending[3]);
        assertEquals(2, frame.acknowledgement(54)[3]);
    }

    @Test
    public void revisionsRollOverAndLegacyPacketsCannotOverwriteAFramedImage() {
        byte[] old = new byte[Framebuffer.BAND_SIZE];
        byte[] raw = new byte[Framebuffer.BAND_SIZE];
        ProjectionFrame frame = initial(Integer.MAX_VALUE, old);
        int[] next = image(Integer.MAX_VALUE);
        next[0] = Integer.MIN_VALUE;
        frame.accept(0, Integer.MIN_VALUE, raw, true, next, 2);
        frame.accept(0, Integer.MAX_VALUE, old, true, image(Integer.MAX_VALUE), 3);
        frame.accept(0, Integer.MIN_VALUE + 1, old, false, null, 4);
        assertSame(raw, frame.pending[0]);
        assertEquals(Integer.MIN_VALUE, frame.acknowledgement(4)[0]);
        frame = new ProjectionFrame();
        frame.accept(0, 1, old, false, null, 2);
        assertFalse(frame.framed());
        assertSame(old, frame.pending[0]);
    }
}
