/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.serialization.serializers;

import java.nio.ByteBuffer;

import javax.annotation.Nullable;

import li.cil.ceres.api.DeserializationVisitor;
import li.cil.ceres.api.SerializationException;
import li.cil.ceres.api.SerializationVisitor;
import li.cil.ceres.api.Serializer;
import li.cil.sedna.utils.BoundedByteArrayQueue;

public final class BoundedByteArrayQueueSerializer implements Serializer<BoundedByteArrayQueue> {

    @Override
    public void serialize(final SerializationVisitor visitor, final Class<BoundedByteArrayQueue> type,
        final Object value) throws SerializationException {
        final BoundedByteArrayQueue queue = (BoundedByteArrayQueue) value;
        final byte[][] values = queue.toArray();

        int length = 0; // Same as queue.byteSize() + values.length * Integer.BYTES, but explicit.
        for (final byte[] entry : values) {
            length += Integer.BYTES + entry.length;
        }

        final ByteBuffer buffer = ByteBuffer.allocate(length);
        for (final byte[] entry : values) {
            buffer.putInt(entry.length);
            buffer.put(entry);
        }

        visitor.putInt("capacity", queue.capacity());
        visitor.putObject("values", byte[].class, buffer.array());
    }

    @Override
    public BoundedByteArrayQueue deserialize(final DeserializationVisitor visitor,
        final Class<BoundedByteArrayQueue> type, @Nullable final Object value) throws SerializationException {
        BoundedByteArrayQueue queue = (BoundedByteArrayQueue) value;
        final int capacity = visitor.getInt("capacity");
        if (!visitor.exists("values")) {
            return queue;
        }

        if (capacity < 0 || (queue != null && capacity > queue.capacity())) {
            throw new SerializationException("Invalid saved queue capacity [" + capacity + "].");
        }
        // Every entry holds at least one data byte and carries a four-byte length prefix.
        final int maxBytes = (int) Math.min(Integer.MAX_VALUE, (long) capacity * (Integer.BYTES + 1));
        final byte[] values = (byte[]) visitor.getBoundedArray("values", byte[].class, null, maxBytes);
        if (values == null) {
            return null;
        }

        if (queue == null) {
            queue = new BoundedByteArrayQueue(capacity);
        }

        queue.clear();
        final ByteBuffer buffer = ByteBuffer.wrap(values);
        while (buffer.hasRemaining()) {
            if (buffer.remaining() < Integer.BYTES) {
                throw new SerializationException("Truncated queue data.");
            }

            final int length = buffer.getInt();
            if (length <= 0 || length > buffer.remaining() || length > capacity - queue.byteSize()) {
                throw new SerializationException("Invalid queue entry of length [" + length + "].");
            }

            final byte[] entry = new byte[length];
            buffer.get(entry);
            queue.offer(entry);
        }

        return queue;
    }
}
