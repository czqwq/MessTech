/* SPDX-License-Identifier: MIT */

package li.cil.oc2.io;

import java.io.InputStream;

/** Internal name retained for callbacks shipped by the 1.7.10 port. */
public final class IOInputStream extends li.cil.oc2.api.bus.device.io.IOInputStream {

    public IOInputStream(InputStream stream) {
        super(stream);
    }
}
