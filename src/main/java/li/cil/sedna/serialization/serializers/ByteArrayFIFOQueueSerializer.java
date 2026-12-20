/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.serialization.serializers;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.bytes.ByteArrayFIFOQueue;
import li.cil.ceres.api.DeserializationVisitor;
import li.cil.ceres.api.SerializationException;
import li.cil.ceres.api.SerializationVisitor;
import li.cil.ceres.api.Serializer;
import li.cil.sedna.device.virtio.VirtIODeviceSpec;

public final class ByteArrayFIFOQueueSerializer implements Serializer<ByteArrayFIFOQueue> {

    @Override
    public void serialize(final SerializationVisitor visitor, final Class<ByteArrayFIFOQueue> type, final Object value)
        throws SerializationException {
        final ByteArrayFIFOQueue queue = (ByteArrayFIFOQueue) value;
        final byte[] values = new byte[queue.size()];
        // Can't iterate ByteArrayFIFOQueue, so we have to read all and then put it back :/
        for (int i = 0; i < values.length; i++) {
            values[i] = queue.dequeueByte();
        }
        for (int i = 0; i < values.length; i++) {
            queue.enqueue(values[i]);
        }
        visitor.putObject("values", byte[].class, values);
    }

    @Override
    public ByteArrayFIFOQueue deserialize(final DeserializationVisitor visitor, final Class<ByteArrayFIFOQueue> type,
        @Nullable final Object value) throws SerializationException {
        ByteArrayFIFOQueue queue = (ByteArrayFIFOQueue) value;
        if (!visitor.exists("values")) {
            return queue;
        }

        // The largest UART or console FIFO contains at most one transmit descriptor chain.
        final byte[] values = (byte[]) visitor
            .getBoundedArray("values", byte[].class, null, VirtIODeviceSpec.MAX_CHAIN_BYTES);
        if (values == null) {
            return null;
        }

        if (queue == null) {
            queue = new ByteArrayFIFOQueue();
        }

        queue.clear();
        for (int i = 0; i < values.length; i++) {
            queue.enqueue(values[i]);
        }

        return queue;
    }
}
