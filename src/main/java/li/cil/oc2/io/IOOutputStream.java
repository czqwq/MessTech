/* SPDX-License-Identifier: MIT */

package li.cil.oc2.io;

import java.io.OutputStream;

/** Internal name retained for callbacks shipped by the 1.7.10 port. */
public final class IOOutputStream extends li.cil.oc2.api.bus.device.io.IOOutputStream {

    public IOOutputStream(OutputStream stream) {
        super(stream);
    }
}
