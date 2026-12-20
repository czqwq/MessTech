/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.provider;

import java.util.Optional;

import li.cil.oc2.api.bus.device.ItemDevice;

/** Creates a peripheral for a matching stack in the host's card or module slots. */
@FunctionalInterface
public interface ItemDeviceProvider {

    Optional<ItemDevice> getDevice(ItemDeviceQuery query);

    /** Additional non-negative energy per running tick for a present device. */
    default int getEnergyConsumption(ItemDeviceQuery query) {
        return 0;
    }
}
