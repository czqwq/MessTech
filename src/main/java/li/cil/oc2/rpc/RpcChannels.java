/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.nio.ByteBuffer;
import java.util.Arrays;

import li.cil.ceres.api.Serialized;
import li.cil.sedna.api.device.serial.SerialDevice;

/**
 * OC2 has three independent virtio serial ports. At most one request may await the server thread.
 * Saving raw frames and cursors also covers suspending a guest partway through a binary transfer.
 */
final class RpcChannels {

    private static final byte[] EMPTY = new byte[0];
    private static final int DRAIN_BUDGET = 64 * 1024;
    private static final int NOTICE_SPACE = 128;

    private final SerialDevice rpc;
    private final SerialDevice blob;
    private final SerialDevice event;
    private final ByteBuffer discard = ByteBuffer.allocate(256);

    @Serialized
    final byte[] request = new byte[RpcCodec.MAX_REQUEST];
    @Serialized
    int requestLength;
    @Serialized
    byte[] payload = EMPTY;
    @Serialized
    int payloadLength;
    @Serialized
    boolean pending;

    @Serialized
    private byte[] reply;
    @Serialized
    private int replyOffset;
    @Serialized
    private byte[] result;
    @Serialized
    private int resultOffset;

    @Serialized
    private final byte[] events = new byte[RpcCodec.MAX_EVENTS + NOTICE_SPACE];
    @Serialized
    private int head;
    @Serialized
    private int size;
    @Serialized
    private int dropped;
    @Serialized
    private int noticeRemaining;

    RpcChannels(SerialDevice rpc, SerialDevice blob, SerialDevice event) {
        this.rpc = rpc;
        this.blob = blob;
        this.event = event;
    }

    boolean poll() {
        if (pending) return false;
        if (reply == null && result == null && readPayload()) readFrame();
        return pending;
    }

    void flush(int generation) {
        if (result != null) {
            while (resultOffset < result.length && blob.canPutByte()) {
                blob.putByte(result[resultOffset++]);
            }
            if (resultOffset == result.length) result = null;
        }
        // Large results exceed the virtqueue. Send the JSON descriptor in parallel, so the guest can start reading.
        blob.flush();
        if (reply != null) {
            while (replyOffset < reply.length && rpc.canPutByte()) {
                rpc.putByte(reply[replyOffset++]);
            }
            if (replyOffset == reply.length) reply = null;
        }
        rpc.flush();
        drain(event);
        flushEvents(generation);
    }

    void respond(RpcCodec.Packet packet) {
        reply = packet.frame();
        result = packet.payload();
        replyOffset = 0;
        resultOffset = 0;
        requestLength = 0;
        payloadLength = 0;
        payload = EMPTY;
        pending = false;
    }

    private void readFrame() {
        for (int i = 0; i < DRAIN_BUDGET; i++) {
            int value = rpc.read();
            if (value < 0) return;
            if (value == 0) {
                if (requestLength == 0) continue;
                pending = true;
                return;
            }
            if (requestLength == request.length) requestLength = -1;
            if (requestLength >= 0) request[requestLength++] = (byte) value;
        }
    }

    private boolean readPayload() {
        if (payloadLength < 0) return drain(blob);
        while (true) {
            if (payloadLength == payload.length) {
                int next = blob.read();
                if (next < 0) return true;
                if (payloadLength == RpcCodec.MAX_PAYLOAD) {
                    payloadLength = -1;
                    return drain(blob);
                }
                // An idle VM does not allocate or save half a megabyte of empty payload space.
                payload = Arrays.copyOf(payload, Math.max(4096, payload.length * 2));
                payload[payloadLength++] = (byte) next;
            }
            int count = blob.read(payload, payloadLength, payload.length - payloadLength);
            if (count <= 0) return true;
            payloadLength += count;
        }
    }

    private boolean drain(SerialDevice port) {
        for (int remaining = DRAIN_BUDGET; remaining > 0;) {
            discard.clear();
            int count = port.read(discard);
            if (count <= 0) return true;
            remaining -= count;
        }
        return false;
    }

    synchronized boolean enqueue(byte[] frame) {
        if (size + frame.length > RpcCodec.MAX_EVENTS) {
            drop();
            return false;
        }
        append(frame);
        return true;
    }

    synchronized void drop() {
        if (dropped < Integer.MAX_VALUE) dropped++;
    }

    private void append(byte[] frame) {
        int tail = (head + size) % events.length;
        int first = Math.min(events.length - tail, frame.length);
        System.arraycopy(frame, 0, events, tail, first);
        System.arraycopy(frame, first, events, 0, frame.length - first);
        size += frame.length;
    }

    private synchronized void flushEvents(int generation) {
        // Reserve room for one notice even when the guest is not draining the event channel.
        if (dropped > 0 && noticeRemaining == 0) {
            append(
                RpcCodec.encode("eventsDropped", 0, generation, null, dropped, true)
                    .frame());
            noticeRemaining = size;
            dropped = 0;
        }
        while (size > 0 && event.canPutByte()) {
            event.putByte(events[head]);
            head = (head + 1) % events.length;
            size--;
            if (noticeRemaining > 0) noticeRemaining--;
        }
        event.flush();
    }
}
