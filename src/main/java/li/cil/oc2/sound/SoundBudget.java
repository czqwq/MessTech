/* SPDX-License-Identifier: MIT */

package li.cil.oc2.sound;

/** One server-wide token bucket. Account for each recipient separately, allowing a half-second burst. */
final class SoundBudget {

    private int limit;
    private double available;
    private long last;

    void update(int bytesPerSecond, long now) {
        if (bytesPerSecond <= 0) {
            limit = 0;
            available = 0;
        } else {
            double ceiling = Math.max(SoundStream.MAX_SAMPLES + 2 * SoundMessage.HEADER_BYTES, bytesPerSecond / 2.0);
            if (limit == 0) {
                available = bytesPerSecond / 2.0;
            } else {
                double seconds = Math.max(0, now - last) / 1_000_000_000.0;
                available = Math.min(ceiling, available + seconds * bytesPerSecond);
            }
            limit = bytesPerSecond;
        }
        last = now;
    }

    boolean take(int bytes) {
        if (bytes <= 0 || bytes > available) return false;
        available -= bytes;
        return true;
    }

    /** Prepay the eventual STOP when a listener first hears this card, so stopping never waits on the budget. */
    int payload(boolean newListener) {
        return (int) available - overhead(newListener);
    }

    boolean takeFrame(int samples, boolean newListener) {
        return samples > 0 && take(samples + overhead(newListener));
    }

    private static int overhead(boolean newListener) {
        return SoundMessage.HEADER_BYTES * (newListener ? 2 : 1);
    }
}
