/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.riscv;

import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Function;

import li.cil.sedna.api.Sizes;
import li.cil.sedna.api.device.MemoryMappedDevice;
import li.cil.sedna.api.device.PhysicalMemory;
import li.cil.sedna.api.memory.MemoryRange;
import li.cil.sedna.api.memory.MemoryRangeAllocationStrategy;

public final class R5MemoryRangeAllocationStrategy implements MemoryRangeAllocationStrategy {

    public static final long PHYSICAL_MEMORY_FIRST = 0x80000000L;
    public static final long PHYSICAL_MEMORY_LAST = 0xFFFFFFFFL;
    public static final long DEVICE_MEMORY_FIRST = 0x10000000L;
    public static final long DEVICE_MEMORY_LAST = 0x7FFFFFFFL;

    @Override
    public OptionalLong findMemoryRange(final MemoryMappedDevice device,
        final Function<MemoryRange, Optional<? extends MemoryRange>> intersectProvider) {
        return findMemoryRange(device, intersectProvider, 0);
    }

    @Override
    public OptionalLong findMemoryRange(final MemoryMappedDevice device,
        final Function<MemoryRange, Optional<? extends MemoryRange>> intersectProvider, final long start) {
        if (device.getLength() <= 0) {
            return OptionalLong.empty();
        }

        final long clampedStart, end;
        if (device instanceof PhysicalMemory) {
            clampedStart = Math.max(PHYSICAL_MEMORY_FIRST, start);
            end = PHYSICAL_MEMORY_LAST - device.getLength() + 1;
        } else {
            clampedStart = Math.max(DEVICE_MEMORY_FIRST, start);
            end = DEVICE_MEMORY_LAST - device.getLength() + 1;
        }

        return findFreeRange(clampedStart, end, device.getLength(), intersectProvider);
    }

    private OptionalLong findFreeRange(long start, final long end, final int size,
        final Function<MemoryRange, Optional<? extends MemoryRange>> intersectProvider) {
        // "end" is already the last possible start address, with the size deducted once.
        // Check the aligned address too. Both R5 windows are below 2^32, so alignment cannot overflow.
        while (start <= end) {
            long mask = Sizes.SIZE_64_BYTES - 1L;
            start = (start + mask) & ~mask;
            if (start > end) break;
            Optional<? extends MemoryRange> intersect = intersectProvider.apply(MemoryRange.at(start, size));
            if (!intersect.isPresent()) return OptionalLong.of(start);
            long occupiedEnd = intersect.get().end;
            if (occupiedEnd < start || occupiedEnd >= end) break;
            start = occupiedEnd + 1;
        }
        return OptionalLong.empty();
    }
}
