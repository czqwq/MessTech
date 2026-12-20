/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.object;

import li.cil.oc2.api.bus.device.io.IOBusContext;
import li.cil.oc2.api.bus.device.rpc.RPCBusContext;

/**
 * Optional hooks on an {@link ObjectDevice} callback target. A device reachable from several
 * computers gets one context per connection. Acquire resources only when a bus actually mounts.
 */
public interface LifecycleAwareDevice {

    default void onDeviceMounted(RPCBusContext context) {}

    default void onDeviceUnmounted(RPCBusContext context) {}

    default void onIODeviceMounted(IOBusContext context) {}

    default void onIODeviceUnmounted(IOBusContext context) {}

    /** After the last protocol of this attachment unmounts. A subsequent boot can mount again. */
    default void onDeviceDisposed() {}
}
