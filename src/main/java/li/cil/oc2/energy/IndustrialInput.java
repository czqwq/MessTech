/* SPDX-License-Identifier: MIT */

package li.cil.oc2.energy;

import java.util.function.IntUnaryOperator;

/** IC2 packets can carry fractional EU, while the OC2 buffer and RF interfaces store integral RF. */
final class IndustrialInput {

    private double fraction;

    IndustrialInput(double fraction) {
        this.fraction = fraction >= 0 && fraction < 1 ? fraction : 0;
    }

    double fraction() {
        return fraction;
    }

    double demand(int room, int euToRfPercent) {
        if (room <= 0 || euToRfPercent <= 0) return 0;
        return (room - fraction) * 100.0 / euToRfPercent;
    }

    /** Returns the unused EU from this packet. Never refund RF already retained from an earlier packet. */
    double inject(double amount, int room, int euToRfPercent, IntUnaryOperator receive) {
        if (!(amount > 0) || !Double.isFinite(amount) || room <= 0 || euToRfPercent <= 0) return amount;
        double demand = demand(room, euToRfPercent);
        double accepted = Math.min(amount, demand);
        // A packet may be so large that returning the remainder rounds back to the full packet.
        // Reject it before changing the buffer, including the case where only one RF would fit.
        if (amount - accepted == amount) return amount;
        double converted = amount >= demand ? room : Math.min(room, fraction + amount * euToRfPercent / 100.0);
        int whole = (int) converted;
        if (whole > 0) {
            int stored = receive.applyAsInt(whole);
            if (stored <= 0) return amount;
            if (stored < whole) {
                accepted = (stored - fraction) * 100.0 / euToRfPercent;
                fraction = 0;
                return Math.max(0, amount - accepted);
            }
        }
        fraction = converted - whole;
        return amount - accepted;
    }
}
