package com.refinedmods.refinedstorage.legacy.grid;

/** Integer-only slot labels. The tooltip keeps the exact count in items or mB. */
final class GridAmounts {

    private static final String[] SUFFIX = { "", "K", "M", "G", "T", "P", "E" };

    private GridAmounts() {}

    static String compact(long amount, boolean fluid) {
        if (fluid && amount < 1000) return amount + "mB";
        long unit = fluid ? 1000 : 1;
        int tier = 0;
        while (amount / unit >= 1000 && tier + 1 < SUFFIX.length) {
            tier++;
            unit *= 1000;
        }
        long whole = amount / unit;
        long decimal = unit == 1 || whole >= 10 ? 0 : (amount % unit) / (unit / 10);
        return (decimal == 0 ? Long.toString(whole) : whole + "." + decimal) + SUFFIX[tier] + (fluid ? "B" : "");
    }

    static int initial(boolean fluid) {
        return fluid ? 1000 : 1;
    }

    static int adjusted(int current, int delta) {
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, (long) current + delta));
    }

    static int parse(String value) {
        try {
            return Math.max(0, Integer.parseInt(value));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    static int take(long stored, int limit, boolean half, int request) {
        if (request <= 0 || limit <= 0 || stored <= 0) return 0;
        int stack = (int) Math.min(stored, limit);
        if (half && stack > 1) stack /= 2;
        return Math.min(stack, request);
    }
}
