/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.api.memory;

import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Function;

import li.cil.sedna.api.device.MemoryMappedDevice;

public interface MemoryRangeAllocationStrategy {

    OptionalLong findMemoryRange(MemoryMappedDevice device,
        Function<MemoryRange, Optional<? extends MemoryRange>> intersectProvider);

    OptionalLong findMemoryRange(MemoryMappedDevice device,
        Function<MemoryRange, Optional<? extends MemoryRange>> intersectProvider, long start);

    static Function<MemoryRange, Optional<? extends MemoryRange>> getMemoryMapIntersectionProvider(
        final MemoryMap memoryMap) {
        return memoryMap::getMemoryRange;
    }
}
