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
            double ceiling = Math.max(SoundStream.MAX_SAMPLES + 32, bytesPerSecond / 2.0);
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
}
