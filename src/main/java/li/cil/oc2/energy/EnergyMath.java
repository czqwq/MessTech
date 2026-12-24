/* SPDX-License-Identifier: MIT */

package li.cil.oc2.energy;

/** Arithmetic shared by CPU, storage and bus power accounting. Round only once per upstream device. */
final class EnergyMath {

    private EnergyMath() {}

    static int cpu(int base, int frequency, int nominal) {
        if (base <= 0) return 0;
        return Math.max(base, round((double) base * frequency / Math.max(1, nominal)));
    }

    static int storage(int capacity, double perMegabyte) {
        return Math.max(1, round(Math.max(0, capacity) * perMegabyte / (1024 * 1024)));
    }

    static int round(double value) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, Math.round(value)));
    }

    static int total(double value) {
        // A double-to-int conversion saturates instead of wrapping a large total into negative RF.
        return (int) Math.ceil(Math.max(0, value));
    }

    /** A battery can supply the charger's IC2 input again. Never return more EU than that input would cost. */
    static double batteryRate(int rfToEuPercent, int euToRfPercent) {
        if (rfToEuPercent <= 0) return 0;
        if (euToRfPercent <= 0) return rfToEuPercent;
        return Math.min(rfToEuPercent, 10_000.0 / euToRfPercent);
    }

    static boolean safeTransformerRate(int rfToEuPercent, int euToRfPercent) {
        // A GT transformer divides by the reverse rate after a successful one-RF probe.
        return rfToEuPercent > 0 && (long) rfToEuPercent * euToRfPercent <= 10_000;
    }

    static int chargeCost(double chargedEU, double rfToEuPercent, int offeredRF) {
        if (!(chargedEU > 0) || !(rfToEuPercent > 0) || offeredRF <= 0) return 0;
        return Math.min(offeredRF, total(chargedEU * 100.0 / rfToEuPercent));
    }

    static int fromSurplus(int offeredRF, double ratio, double surplus) {
        double offered = offeredRF * ratio;
        if (!(offered > 0) || !Double.isFinite(offered) || !(surplus >= 0 && surplus < offered)) return 0;
        // A partial OC acceptance is reported as the unused amount. Avoid a one-RF overcharge when subtracting
        // nearly equal floating point amounts before rounding a genuinely fractional RF up.
        double used = (offered - surplus) / ratio;
        double nearest = Math.rint(used);
        if (Math.abs(used - nearest) <= 2 * Math.ulp(offered) / ratio) used = nearest;
        return Math.max(1, Math.min(offeredRF, total(used)));
    }
}
