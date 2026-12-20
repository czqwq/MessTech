/* SPDX-License-Identifier: MIT */

package li.cil.oc2.io;

import java.util.Optional;

import li.cil.sedna.api.device.Device;
import li.cil.sedna.api.devicetree.DevicePropertyNames;
import li.cil.sedna.api.devicetree.DeviceTree;
import li.cil.sedna.api.devicetree.DeviceTreeProvider;
import li.cil.sedna.api.memory.MemoryMap;

final class IODeviceBusWindowProvider implements DeviceTreeProvider {

    @Override
    public Optional<String> getName(final Device device) {
        return Optional.of("oc2-mlapi");
    }

    @Override
    public void visit(final DeviceTree node, final MemoryMap memoryMap, final Device device) {
        node.addProp(DevicePropertyNames.COMPATIBLE, "oc2,mlapi");
    }
}
