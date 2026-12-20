package com.refinedmods.refinedstorage.legacy.power;

/** The GT conversion factor is RF per 100 EU. Both APIs share a single, bounded RF balance. */
final class PowerConversion {

    private PowerConversion() {}

    static double fraction(double rf) {
        return rf > 0 && rf < 1 ? rf : 0;
    }

    static int receiveRF(int amount, double stored, long capacity) {
        if (amount <= 0 || !(stored >= 0) || stored >= capacity) return 0;
        // RF transfers must be whole numbers. Keep the fractional EU credit for the next operation.
        return (int) Math.min(amount, capacity - stored);
    }

    static double eu(double rf, int ratio) {
        return rf > 0 && ratio > 0 ? rf * 100.0 / ratio : 0;
    }

    static Transfer charge(double amount, double stored, long capacity, int ratio) {
        if (!(amount > 0) || !(stored >= 0) || stored >= capacity || ratio <= 0) return new Transfer(0, stored);
        double demand = eu(capacity - stored, ratio);
        double accepted = Math.min(demand, amount);
        // The IC2 item manager uses positive infinity as a "fill to capacity" query.
        double next = amount >= demand ? capacity : Math.min(capacity, normalize(stored + accepted * ratio / 100.0));
        if (next <= stored) return new Transfer(0, stored);
        return new Transfer(accepted, next);
    }

    static Transfer packet(double amount, double stored, long capacity, int ratio) {
        if (!Double.isFinite(amount)) return new Transfer(0, stored);
        Transfer transfer = charge(amount, stored, capacity, ratio);
        // A very large offer can make even a partial refund round to the whole packet.
        return transfer.remainder(amount) == amount ? new Transfer(0, stored) : transfer;
    }

    static Transfer chargeItem(double amount, double stored, long capacity, int ratio) {
        Transfer transfer = charge(amount, stored, capacity, ratio);
        // GTModHandler.chargeElectricItem debits an integer number of EU. A fractional final debit would
        // otherwise be truncated to zero. Preserve IC2's fractional offers and infinite capacity queries.
        if (amount > 0 && amount <= Integer.MAX_VALUE && amount == Math.rint(amount)) {
            return new Transfer(Math.ceil(transfer.accepted()), transfer.stored());
        }
        return transfer;
    }

    private static double normalize(double rf) {
        // Avoid losing the last usable RF when e.g. ten 0.1 RF credits arrive in separate IC2 packets.
        double nearest = Math.rint(rf);
        return Math.abs(rf - nearest) <= 4 * Math.ulp(rf) ? nearest : rf;
    }

    static Transfer discharge(double amount, double stored, int ratio) {
        if (!(amount > 0) || !(stored > 0) || ratio <= 0) return new Transfer(0, stored);
        double available = eu(stored, ratio);
        if (amount >= available) return new Transfer(available, 0);
        double next = Math.max(0, normalize(stored - amount * ratio / 100.0));
        return next < stored ? new Transfer(amount, next) : new Transfer(0, stored);
    }

    /** IC2 items report accepted EU, tiles report the unconsumed portion of the offered packet. */
    record Transfer(double accepted, double stored) {

        double remainder(double offered) {
            return offered - accepted;
        }
    }

    // Same four bands as ControllerNetworkNode#getState.
    static int level(long stored, long capacity) {
        if (capacity <= 0 || stored <= 0) return 0;
        if (stored >= capacity) return 3;
        double fraction = (double) stored / capacity;
        if (fraction >= 0.4) return 3;
        if (fraction >= 0.3) return 2;
        return fraction >= 0.01 ? 1 : 0;
    }
}
