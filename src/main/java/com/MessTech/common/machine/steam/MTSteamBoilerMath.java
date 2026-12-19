package com.MessTech.common.machine.steam;

import static gregtech.api.enums.GTValues.STEAM_PER_WATER;

/** Rates are ordinary litres per tick. Fuel is stored as the litres it buys at the base setting. */
final class MTSteamBoilerMath {

    private MTSteamBoilerMath() {}

    static long steamBudget(int rawBurnTicks, int originalEUt, int runtimePercent) {
        // Match the integer runtimeBoost and minimum tick of GT's large boiler before applying the yield bonus.
        long originalTicks = Math.max(1L, rawBurnTicks * (long) runtimePercent / 100);
        return originalTicks * originalEUt * 2L * 5L;
    }

    static int steamPerTick(int originalEUt, boolean highTier, int throttle, int overclock) {
        int adjustedEUt = Math.max(25, originalEUt - (highTier ? 75 : 25) * throttle);
        return adjustedEUt * 3 * (overclock + 2);
    }

    static long fuelCost(int litres, int overclock) {
        // (3/1.5, 4/2, 5/2.5, 6/3) all cost twice the base fuel per litre.
        return overclock == 0 ? litres : litres * 2L;
    }

    // FluidStack.isFluidEqual also compares NBT. Only the registered fluid matters for boiling.
    static boolean isFeedWater(String fluidName) {
        return "water".equals(fluidName) || "ic2distilledwater".equals(fluidName);
    }

    static int waterLimitedSteam(int capacity, long waterLitres, int waterCredit) {
        return (int) Math.min(capacity, waterLitres * STEAM_PER_WATER + waterCredit);
    }

    static int waterNeeded(int litres, int waterCredit) {
        long shortfall = Math.max(0L, (long) litres - waterCredit);
        return (int) ((shortfall + STEAM_PER_WATER - 1) / STEAM_PER_WATER);
    }

    static int waterCreditAfter(int litres, int waterCredit) {
        return (int) (waterCredit + (long) waterNeeded(litres, waterCredit) * STEAM_PER_WATER - litres);
    }
}
