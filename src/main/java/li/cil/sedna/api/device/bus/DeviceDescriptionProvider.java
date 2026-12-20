/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.api.device.bus;

import java.util.List;

import li.cil.sedna.api.device.Device;

@FunctionalInterface
public interface DeviceDescriptionProvider {

    List<DeviceDescription> getDescriptions(final Device device);

    static DeviceDescriptionProvider of(final DeviceDescription description) {
        final List<DeviceDescription> descriptions = List.of(description);
        return device -> descriptions;
    }
}
