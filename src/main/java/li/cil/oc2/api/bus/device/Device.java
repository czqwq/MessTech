/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device;

/**
 * A callback-based peripheral. Implement directly for custom adapters, or return an
 * {@link li.cil.oc2.api.bus.device.object.ObjectDevice} from a device provider.
 */
public interface Device {

    /** High-level type name visible in the guest device list. */
    String getTypeName();

    /** The object containing public annotated methods. Stable for the lifetime of this device. */
    Object getCallbacks();

    /** Called once the last bus using this attachment has unmounted. A reboot may reuse it. */
    default void dispose() {}
}
