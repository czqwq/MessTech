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
        pending.clear();
        counts.clear();
    }

    void drain() {
        Entry[] batch;
        synchronized (this) {
            if (pending.isEmpty()) return;
            // Work scheduled while dispatching must not turn a tick into an unbounded loop.
            batch = pending.toArray(new Entry[pending.size()]);
            clear();
        }
        for (Entry entry : batch) {
            try {
                entry.task()
                    .run();
            } catch (RuntimeException error) {
                OC2.LOG.error("Failed to process an OC2 network event", error);
            }
        }
    }
}
