package com.refinedmods.refinedstorage.legacy.grid;

/**
 * Incremental maximum search. Grow from a single unit so small recipes never have to plan an absurdly
 * large batch. Once an upper bound is known, bisect the interval of untested quantities.
 */
final class GridMaximum {

    private int available;
    private int candidate = 1;
    private long upper = (long) Integer.MAX_VALUE + 1;

    int candidate() {
        return candidate;
    }

    int available() {
        return available;
    }

    /** Returns true when every larger quantity has been ruled out. */
    boolean advance(boolean success) {
        if (success) available = candidate;
        else upper = candidate;
        if (upper - available <= 1) return true;
        candidate = upper > Integer.MAX_VALUE ? (int) Math.min(Integer.MAX_VALUE, 2L * available)
            : (int) ((upper + available) / 2);
        return false;
    }
}
