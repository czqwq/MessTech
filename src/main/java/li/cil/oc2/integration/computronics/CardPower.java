/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.computronics;

import java.util.concurrent.Callable;

import li.cil.oc.api.network.Connector;
import li.cil.oc2.MachineHost;

/**
 * Computronics checks its OC connector inside the native callback. Offer RF only while the driver can actually
 * consume it. In particular there is no idle RF -> OC pump competing with the OC -> RF charger.
 */
final class CardPower {

    // Bounds the temporary buffer on large, custom-capacity cases. The standard case stores less than this.
    static final int MAX_RF = 16_384;

    private CardPower() {}

    static boolean consumes(String component, String method) {
        return switch (component) {
            case "particle" -> "spawn".equals(method);
            case "beep" -> "beep".equals(method);
            case "noise" -> "play".equals(method) || "process".equals(method);
            case "sound" -> "process".equals(method);
            case "radar" -> ComputronicsCalls.isScan(method);
            case "colors" -> "setColor".equals(method) || "resetColor".equals(method);
            default -> false;
        };
    }

    static double capacity(int hostCapacity, double ratio) {
        double amount = Math.min(MAX_RF, hostCapacity) * ratio;
        return Double.isFinite(amount) && amount > 0 ? amount : 0;
    }

    static double radarCapacity(double nativeCapacity, double minimum) {
        // RobotUpgradeRadar sizes its connector for getEntities (1.75x), but getItems costs 2x.
        // There is no external OC supply on a robot to pay the difference at the configured maximum range.
        double scan = Math.ceil(nativeCapacity / 1.75 * 2);
        return Double.isFinite(scan) ? Math.max(scan, minimum) : minimum;
    }

    /**
     * For isolated robot upgrades only, when OC2 power usage is disabled. Never subscribe the case to free OC power.
     */
    static <T> T unmetered(Connector connector, Callable<T> action) throws Exception {
        double before = connector.localBuffer();
        double room = connector.localBufferSize() - before;
        if (!(room > 0) || !Double.isFinite(room)) return action.call();
        connector.changeBuffer(room);
        try {
            return action.call();
        } finally {
            double unused = connector.localBuffer() - before;
            if (unused > 0) connector.changeBuffer(-Math.min(room, unused));
        }
    }

    static <T> T call(MachineHost host, Connector connector, double ratio, Callable<T> action) throws Exception {
        if (!(ratio > 0) || !Double.isFinite(ratio)) return action.call();
        double room = connector.localBufferSize() - connector.localBuffer();
        // Each local connector is capped at mount time. An unusually expensive radar can exceed the case limit.
        int reserved = Math.min(host.energy(), (int) Math.ceil(room / ratio));
        if (reserved <= 0 || !host.consumeEnergy(reserved, false)) return action.call();
        double offered = Math.min(room, reserved * ratio);
        double accepted = offered - connector.changeBuffer(offered);
        try {
            return action.call();
        } finally {
            // changeBuffer consumes locally first, then globally. Reclaiming the offer this way lets an existing
            // OC supply pay first, regardless of which connector OC chose for the original tryChangeBuffer().
            double shortfall = -connector.changeBuffer(-accepted);
            // Subtracting a small cost from a large offer can leave a one-ulp tail. For example, 0.2 OC out of
            // 1638.4 OC would otherwise charge 3 RF at 0.1 OC/RF. Never round a positive cost down to zero.
            double cost = shortfall / ratio;
            double whole = Math.rint(cost);
            boolean integral = whole > 0 && Math.abs(shortfall - whole * ratio) <= Math.ulp(accepted);
            int spent = Math.min(reserved, Math.max(0, (int) (integral ? whole : Math.ceil(cost))));
            if (reserved > spent) host.receiveEnergy(reserved - spent, false);
            // RF is integral. Keep any prepaid sub-RF remainder available to the next native callback.
            double fraction = spent * ratio - shortfall;
            if (!integral && fraction > 0) connector.changeBuffer(fraction);
        }
    }
}
