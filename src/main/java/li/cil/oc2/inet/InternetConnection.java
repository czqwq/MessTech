/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet;

import java.nio.ByteBuffer;
import java.util.concurrent.ArrayBlockingQueue;

import li.cil.oc2.inet.l2.LinkLocalLayer;

/**
 * One virtual Ethernet adapter. Only immutable frames cross the boundary between the server
 * thread and the network worker, which never accesses the world, tiles, or the energy buffer.
 */
final class InternetConnection {

    private static final int FRAME_QUEUE_SIZE = 64;

    final String origin;
    final int address;
    private final ArrayBlockingQueue<byte[]> toGuest = new ArrayBlockingQueue<>(FRAME_QUEUE_SIZE);
    private final ArrayBlockingQueue<byte[]> toInternet = new ArrayBlockingQueue<>(FRAME_QUEUE_SIZE);
    private final ByteBuffer response = ByteBuffer.allocate(LinkLocalLayer.FRAME_SIZE);
    private final FrameBudget outbound;
    private final FrameBudget inbound;
    private volatile boolean stopped;
    private LinkLocalLayer stack;
    private byte[] pending;

    InternetConnection(String origin, int address, int bytesPerSecond) {
        this.origin = origin;
        this.address = address;
        long now = System.nanoTime();
        outbound = new FrameBudget(bytesPerSecond, now);
        inbound = new FrameBudget(bytesPerSecond, now);
    }

    // Server thread. The queue is single-producer, so an available slot stays free until offer().
    boolean canAccept(byte[] frame) {
        return !stopped && frame.length >= LinkLocalLayer.FRAME_HEADER_SIZE
            && frame.length <= LinkLocalLayer.FRAME_SIZE
            && toInternet.remainingCapacity() > 0;
    }

    void offer(byte[] frame) {
        if (canAccept(frame)) toInternet.offer(frame);
    }

    byte[] poll() {
        return stopped ? null : toGuest.poll();
    }

    boolean isStopped() {
        return stopped;
    }

    void stop() {
        stopped = true;
    }

    // Worker thread. Full queues and exhausted byte budgets apply backpressure to the TCP stack.
    void process(InternetManager manager, FrameBudget sharedOutbound, FrameBudget sharedInbound, long now) {
        if (stack == null) stack = manager.buildStack(origin, address);
        stack.onTick();
        byte[] frame;
        while (!stopped && (frame = toInternet.peek()) != null && outbound.take(sharedOutbound, frame.length, now)) {
            toInternet.remove();
            stack.sendEthernetFrame(ByteBuffer.wrap(frame));
        }

        while (!stopped && toGuest.remainingCapacity() > 0) {
            if (pending == null) {
                response.clear();
                if (!stack.receiveEthernetFrame(response)) break;
                pending = new byte[response.remaining()];
                response.get(pending);
            }
            if (!inbound.take(sharedInbound, pending.length, now)) break;
            toGuest.add(pending);
            pending = null;
        }
    }

    void shutdown() {
        stopped = true;
        toInternet.clear();
        toGuest.clear();
        pending = null;
        if (stack != null) {
            LinkLocalLayer current = stack;
            stack = null;
            current.onStop();
        }
    }
}
