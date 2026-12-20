/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.api;

import java.util.OptionalLong;

import li.cil.sedna.api.device.MemoryMappedDevice;
import li.cil.sedna.api.memory.MemoryMap;
import li.cil.sedna.api.memory.MemoryRangeAllocationStrategy;

/**
 * An address space devices can be mapped into.
 * <p>
 * For architectures with memory mapped IO such as our RISC-V board, this maps into the
 * general memory map. For architectures with a dedicated device bus such as Z80 with
 * it's port bus, this is that separate bus.
 */
public interface DeviceBus {

    MemoryMap getMemoryMap();

    MemoryRangeAllocationStrategy getAllocationStrategy();

    boolean addDevice(long address, MemoryMappedDevice device);

    OptionalLong addDevice(MemoryMappedDevice device);

    void removeDevice(MemoryMappedDevice device);
}
