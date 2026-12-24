/* SPDX-License-Identifier: MIT */

package li.cil.oc2.projector;

/**
 * One viewer's progress through a shared, immutable revision vector. Never queue whole frames for slow
 * viewers. A late acknowledgement can schedule repairs for the next pass but cannot keep this pass open.
 */
final class FrameDelivery {

    private static final int ACK_INTERVAL = 20;
    private final int[] sent;
    private final long[] lastSent = new long[Framebuffer.BAND_COUNT];
    private int[] target;
    private int[] completed;
    private int pending;

    FrameDelivery(int[] seen) {
        sent = seen.clone();
    }

    void acknowledge(int[] seen, long tick) {
        for (int i = 0; i < sent.length; i++) {
            // A watch sent before our latest update reached the player must not restart the frame.
            if (tick - lastSent[i] >= ACK_INTERVAL) sent[i] = seen[i];
        }
    }

    int next(int[] frame, long tick) {
        if (target != frame || pending == 0) {
            target = frame;
            pending = 0;
            for (int i = 0; i < sent.length; i++) {
                if (frame[i] != 0 && frame[i] != sent[i]) pending |= 1 << i;
            }
        }
        int index = -1;
        if (pending != 0) {
            index = Integer.numberOfTrailingZeros(pending);
            pending &= pending - 1;
            sent[index] = frame[index];
            lastSent[index] = tick;
        }
        if (pending == 0) completed = target;
        return index;
    }

    boolean lastInBatch() {
        return pending == 0;
    }

    boolean offered(int[] frame) {
        return completed == frame;
    }
}
