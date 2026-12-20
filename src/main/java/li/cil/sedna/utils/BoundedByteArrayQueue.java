/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.utils;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

import javax.annotation.Nullable;

public final class BoundedByteArrayQueue {

    private final int capacity;
    private final ConcurrentLinkedQueue<byte[]> queue = new ConcurrentLinkedQueue<>();
    private final AtomicInteger size = new AtomicInteger();

    public BoundedByteArrayQueue(final int capacity) {
        this.capacity = capacity;
    }

    public boolean offer(final byte[] value) {
        // Empty entries would never consume the queue's byte budget.
        if (value.length == 0) return false;
        int previous;
        do {
            previous = size.get();
            if (value.length > capacity - previous) return false;
        } while (!size.compareAndSet(previous, previous + value.length));
        queue.offer(value);
        return true;
    }

    @Nullable
    public byte[] peek() {
        return queue.peek();
    }

    @Nullable
    public byte[] poll() {
        final byte[] value = queue.poll();
        if (value != null) {
            size.addAndGet(-value.length);
        }
        return value;
    }

    public boolean isEmpty() {
        return queue.isEmpty();
    }

    public int byteSize() {
        return size.get();
    }

    public int capacity() {
        return capacity;
    }

    public byte[][] toArray() {
        return queue.toArray(new byte[0][]);
    }

    public void clear() {
        while (poll() != null) {}
    }
}
