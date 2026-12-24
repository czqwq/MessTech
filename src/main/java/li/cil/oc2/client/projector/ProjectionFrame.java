/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.projector;

import java.util.Arrays;

import li.cil.oc2.projector.Framebuffer;
import li.cil.oc2.projector.PixelBands;

/** Assemble a complete snapshot before exposing any changed pixels to the GL thread. */
final class ProjectionFrame {

    final byte[][] pending = new byte[Framebuffer.BAND_COUNT][];
    private final byte[][] staging = new byte[Framebuffer.BAND_COUNT][];
    private final int[] seen = new int[Framebuffer.BAND_COUNT];
    private int[] target;
    private int changed;
    private long lastBand;
    private boolean framed;

    boolean framed() {
        return framed;
    }

    int[] acknowledgement(long tick) {
        // If a commit packet itself was lost and the image has stopped changing, ask for a
        // replacement. Its revision may already be staged because of an earlier retransmission.
        if (changed != 0 && target == null && tick - lastBand > 40) {
            int[] repair = seen.clone();
            repair[Integer.numberOfTrailingZeros(changed)] = 0;
            return repair;
        }
        return seen;
    }

    void accept(int band, int revision, byte[] payload, boolean packetFramed, int[] commit, long tick) {
        if (framed && !packetFramed) return;
        int previous = seen[band];
        if (previous != 0 && revision != previous && revision - previous <= 0) return;
        if (previous != revision) {
            byte[] raw = PixelBands.decode(payload);
            if (raw == null) return;
            seen[band] = revision;
            if (!packetFramed) {
                pending[band] = raw;
                return;
            }
            staging[band] = raw;
            changed |= 1 << band;
            lastBand = tick;
            if (target != null && revision - target[band] > 0) target = null;
        }
        if (!packetFramed) return;
        framed = true;
        if (commit != null && current(commit)) target = commit;
        if (target == null || !Arrays.equals(target, seen)) return;
        while (changed != 0) {
            int index = Integer.numberOfTrailingZeros(changed);
            pending[index] = staging[index];
            staging[index] = null;
            changed &= changed - 1;
        }
        target = null;
    }

    private boolean current(int[] commit) {
        for (int i = 0; i < seen.length; i++) {
            if (seen[i] != 0 && commit[i] - seen[i] < 0 || target != null && commit[i] - target[i] < 0) return false;
        }
        return true;
    }
}
