/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.provider;

import java.util.Optional;

import li.cil.oc2.api.bus.device.Device;

/** Register through {@link li.cil.oc2.api.API#registerBlockDeviceProvider(String, BlockDeviceProvider)}. */
@FunctionalInterface
public interface BlockDeviceProvider {

    /** Called during discovery on the server thread, after an access check for this face. */
    Optional<Device> getDevice(BlockDeviceQuery query);
}
