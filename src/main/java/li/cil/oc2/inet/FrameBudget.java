/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet;

import li.cil.oc2.inet.l2.LinkLocalLayer;

/** Worker-only byte credit, with enough burst capacity for one full frame even at low rates. */
final class FrameBudget {

    private final int rate;
    private final double capacity;
    private double available;
    private long last;

    FrameBudget(int rate, long now) {
        if (rate <= 0) throw new IllegalArgumentException("Invalid gateway bandwidth");
        this.rate = rate;
        capacity = Math.max(LinkLocalLayer.FRAME_SIZE, rate / 20.0);
        available = capacity;
        last = now;
    }

    boolean take(FrameBudget shared, int length, long now) {
        if (length < LinkLocalLayer.FRAME_HEADER_SIZE || length > LinkLocalLayer.FRAME_SIZE) return false;
        // Charge very short packets as an ARP request to also bound the number of frames processed.
        int cost = Math.max(length, 42);
        refill(now);
        shared.refill(now);
        if (available < cost || shared.available < cost) return false;
        available -= cost;
        shared.available -= cost;
        return true;
    }

    private void refill(long now) {
        long elapsed = now - last;
        if (elapsed <= 0) return;
        available = Math.min(capacity, available + elapsed * (rate / 1e9));
        last = now;
    }
}
