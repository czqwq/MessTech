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
            default -> false;
        };
    }

    static double capacity(int hostCapacity, double ratio) {
        double amount = Math.min(MAX_RF, hostCapacity) * ratio;
        return Double.isFinite(amount) && amount > 0 ? amount : 0;
    }

    static <T> T call(MachineHost host, Connector connector, double ratio, Callable<T> action) throws Exception {
        if (!(ratio > 0) || !Double.isFinite(ratio)) return action.call();
        double room = connector.localBufferSize() - connector.localBuffer();
        int reserved = Math.min(Math.min(host.energy(), MAX_RF), (int) (room / ratio));
        if (reserved <= 0 || !host.consumeEnergy(reserved, false)) return action.call();
        double offered = reserved * ratio;
        double accepted = offered - connector.changeBuffer(offered);
        try {
            return action.call();
        } finally {
            // changeBuffer consumes locally first, then globally. Reclaiming the offer this way lets an existing
            // OC supply pay first, regardless of which connector OC chose for the original tryChangeBuffer().
            double shortfall = -connector.changeBuffer(-accepted);
            int spent = Math.min(reserved, Math.max(0, (int) Math.ceil(shortfall / ratio)));
            if (reserved > spent) host.receiveEnergy(reserved - spent, false);
            // RF is integral. Keep any prepaid sub-RF remainder available to the next native callback.
            double fraction = spent * ratio - shortfall;
            if (fraction > 0) connector.changeBuffer(fraction);
        }
    }
}
