/* SPDX-License-Identifier: MIT */

package li.cil.oc2.net;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Map;

import li.cil.oc2.OC2;

/** Network threads may enqueue work, but only the game thread drains the queue. */
final class DispatchQueue {

    private record Entry(Object sender, Runnable task) {}

    private final int limit;
    private final int perSender;
    private final ArrayDeque<Entry> pending = new ArrayDeque<>();
    private final Map<Object, Integer> counts = new IdentityHashMap<>();
    private Object connection;
    private volatile long generation;

    DispatchQueue(int limit, int perSender) {
        this.limit = limit;
        this.perSender = perSender;
    }

    synchronized boolean offer(Object sender, Runnable task) {
        if (task == null || pending.size() >= limit) return false;
        if (sender != null) {
            int count = counts.getOrDefault(sender, 0);
            if (count >= perSender) return false;
            counts.put(sender, count + 1);
        }
        pending.addLast(new Entry(sender, task));
        return true;
    }

    synchronized void clear() {
        generation++;
        pending.clear();
        counts.clear();
    }

    synchronized void connected(Object manager, Runnable reset) {
        if (manager == null || connection == manager) return;
        connection = manager;
        clear();
        offer(null, reset);
    }

    synchronized void disconnected(Object manager, Runnable reset) {
        // FML fires this for both close and disconnect, sometimes after another handshake completed.
        if (manager == null || connection != manager) return;
        connection = null;
        clear();
        offer(null, reset);
    }

    void drain() {
        Entry[] batch;
        long active;
        synchronized (this) {
            if (pending.isEmpty()) return;
            // Work scheduled while dispatching must not turn a tick into an unbounded loop.
            batch = pending.toArray(new Entry[pending.size()]);
            active = generation;
            pending.clear();
            counts.clear();
        }
        for (Entry entry : batch) {
            if (active != generation) return;
            try {
                entry.task()
                    .run();
            } catch (RuntimeException error) {
                OC2.LOG.error("Failed to process an OC2 network event", error);
            }
        }
    }
}
