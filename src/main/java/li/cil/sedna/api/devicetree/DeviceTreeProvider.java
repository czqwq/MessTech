/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.api.devicetree;

import java.util.Optional;

import li.cil.sedna.api.device.Device;
import li.cil.sedna.api.memory.MemoryMap;

public interface DeviceTreeProvider {

    default Optional<String> getName(final Device device) {
        return Optional.empty();
    }

    default Optional<DeviceTree> createNode(final DeviceTree root, final MemoryMap memoryMap, final Device device,
        final String deviceName) {
        return Optional.empty();
    }

    void visit(final DeviceTree node, final MemoryMap memoryMap, final Device device);
}
