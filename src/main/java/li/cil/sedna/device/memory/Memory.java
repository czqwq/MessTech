/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.device.memory;

import java.nio.ByteOrder;

import li.cil.sedna.api.device.PhysicalMemory;

public final class Memory {

    public static PhysicalMemory create(final int sizeInBytes) {
        if (ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN) {
            return new ByteBufferMemory(sizeInBytes);
        } else {
            return UnsafeMemory.create(sizeInBytes);
        }
    }
}
