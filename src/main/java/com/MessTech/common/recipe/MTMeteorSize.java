package com.MessTech.common.recipe;

/** Unmodified, unobstructed Blood Magic meteor. Every ore has the same weight. */
public final class MTMeteorSize {

    static final int RADIUS = 114;
    private static final int VOLUME = countBlocks(RADIUS);

    private MTMeteorSize() {}

    public static double averagePerOre(int oreCount) {
        if (oreCount <= 0) throw new IllegalArgumentException("Expected at least one ore");
        return (double) VOLUME / oreCount;
    }

    private static int countBlocks(int radius) {
        // Meteor#createMeteorImpact accepts x² + y² + z² < (radius + 0.5)². Count whole columns of that sphere.
        int limit = radius * (radius + 1);
        int volume = 0;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                int remaining = limit - x * x - z * z;
                if (remaining >= 0) volume += 2 * (int) Math.sqrt(remaining) + 1;
            }
        }
        return volume;
    }
}
