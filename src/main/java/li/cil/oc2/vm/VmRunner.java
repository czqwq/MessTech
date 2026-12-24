/* SPDX-License-Identifier: MIT */

package li.cil.oc2.vm;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import li.cil.oc2.Config;

/** One finite slice per host. A busy pool slows the guests without blocking ordinary world ticks. */
final class VmRunner implements Runnable {

    static final int TICKS_PER_SECOND = 20;
    private static final long SLICE_NANOS = TimeUnit.MILLISECONDS.toNanos(500 / TICKS_PER_SECOND);
    private static final int STEP_CYCLES = 1000;
    private static final AtomicInteger THREAD_ID = new AtomicInteger();
    private static ThreadPoolExecutor workers;

    private final GuestBoard guest;
    private Future<?> pending;
    private volatile boolean interrupted;
    private int cycles;
    private int carry;

    VmRunner(GuestBoard guest) {
        this.guest = guest;
    }

    private static ThreadPoolExecutor pool() {
        if (workers == null) {
            int count = Config.workerCount;
            if (count < 1) count = Math.max(
                1,
                Runtime.getRuntime()
                    .availableProcessors() - 2);
            workers = new ThreadPoolExecutor(
                count,
                count,
                30,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                Worker::new);
            workers.allowCoreThreadTimeOut(true);
        }
        return workers;
    }

    static void shutdown() {
        if (workers == null) return;
        // The server releases and joins every mounted guest before shutting down the executor.
        workers.shutdown();
        workers = null;
    }

    void submit() {
        if (pending != null) throw new IllegalStateException("Previous VM slice was not joined");
        interrupted = false;
        cycles = guest.frequency / TICKS_PER_SECOND;
        carry += guest.frequency % TICKS_PER_SECOND;
        if (carry >= TICKS_PER_SECOND) {
            carry -= TICKS_PER_SECOND;
            cycles++;
        }
        pending = pool().submit(this);
    }

    boolean busy() {
        return pending != null && !pending.isDone();
    }

    void join() throws ExecutionException {
        if (Thread.currentThread() instanceof Worker) {
            throw new IllegalStateException("Cannot wait for a VM slice from a VM worker");
        }
        if (pending == null) return;
        boolean restoreInterrupt = false;
        try {
            if (!pending.isDone()) {
                interrupted = true;
                // Do not wait behind other guests on chunk unload. Only cancel tasks removed from the queue.
                // A cancelled Future alone would not ensure that an already running worker has exited.
                if (workers != null && pending instanceof Runnable queued && workers.remove(queued)) {
                    pending.cancel(false);
                    return;
                }
            }
            for (;;) {
                try {
                    pending.get();
                    return;
                } catch (InterruptedException ignored) {
                    restoreInterrupt = true;
                }
            }
        } finally {
            pending = null;
            if (restoreInterrupt) Thread.currentThread()
                .interrupt();
        }
    }

    @Override
    public void run() {
        long start = System.nanoTime();
        int remaining = cycles;
        while (remaining > 0 && !interrupted) {
            for (int i = 0; i < 32 && remaining > 0 && !interrupted; i++) {
                if (!guest.running() || guest.outputFull()) return;
                int count = Math.min(STEP_CYCLES, remaining);
                guest.step(count);
                remaining -= count;
            }
            if (System.nanoTime() - start >= SLICE_NANOS) return;
        }
    }

    private static final class Worker extends Thread {

        Worker(Runnable job) {
            super(job, "OC2 VM " + THREAD_ID.incrementAndGet());
            setDaemon(true);
        }
    }
}
