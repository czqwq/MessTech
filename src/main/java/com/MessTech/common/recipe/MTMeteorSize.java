package com.MessTech.common.recipe;

/** Unmodified, unobstructed Blood Magic meteor. Every ore has the same weight. */
public record MTMeteorSize(int radius, int volume, int fillerBlocks) {

    public static final int BLOCKS_PER_ORE = 3_250;
    private static final int BASE_RADIUS = 114;
    private static final int BASE_VOLUME = countBlocks(BASE_RADIUS);

    public static MTMeteorSize forOres(int oreCount) {
        if (oreCount <= 0) throw new IllegalArgumentException("Expected at least one ore");
        int target = Math.multiplyExact(oreCount, BLOCKS_PER_ORE);
        int radius = BASE_RADIUS;
        int volume = BASE_VOLUME;
        while (volume < target) volume = countBlocks(++radius);
        return new MTMeteorSize(radius, volume, volume - target);
    }

    float fillerChance() {
        return (float) (100.0 * fillerBlocks / volume);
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
