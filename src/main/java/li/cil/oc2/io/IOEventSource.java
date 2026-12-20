/* SPDX-License-Identifier: MIT */

package li.cil.oc2.io;

/**
 * Optional lifecycle hooks for an MLAPI callback object. A shared device receives a distinct
 * context for each connected computer. The same context is passed back on removal.
 */
public interface IOEventSource {

    void mountIO(IOBusContext context);

    void unmountIO(IOBusContext context);
}
