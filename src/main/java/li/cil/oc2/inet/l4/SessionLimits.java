/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet.l4;

import com.google.common.annotations.VisibleForTesting;

public final class SessionLimits {

    private final int perGateway;
    private final int total;
    private int used;

    public SessionLimits(final int perGateway, final int total) {
        this.perGateway = perGateway;
        this.total = total;
    }

    public boolean tryAcquire(final int usedByGateway, final int gatewayCount) {
        if (used >= total || usedByGateway >= shareFor(gatewayCount)) {
            return false;
        }
        ++used;
        return true;
    }

    @VisibleForTesting
    int shareFor(final int gatewayCount) {
        if (gatewayCount <= 1) {
            return perGateway;
        }
        return Math.min(perGateway, Math.max(1, total / gatewayCount));
    }

    public void release() {
        if (used > 0) {
            --used;
        }
    }

    @VisibleForTesting
    public int getUsed() {
        return used;
    }
}
