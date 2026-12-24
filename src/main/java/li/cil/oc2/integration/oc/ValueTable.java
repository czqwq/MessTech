/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import li.cil.oc.api.machine.Context;
import li.cil.oc.api.machine.Value;
import li.cil.oc.api.network.Component;
import li.cil.oc.server.component.HandleValue;
import li.cil.oc2.OC2;
import li.cil.oc2.rpc.RpcCallbacks;

/**
 * OC userdata belong to their issuing component and to one running guest. They are never made into reflective
 * Java proxies, serialized into NBT, or shared between computers. Disposal removes the token before calling out.
 */
final class ValueTable {

    static final String KEY = "$ocValue";
    static final int LIMIT = 1024;

    private final Context context;
    private final Predicate<Component> visible;
    private final Map<String, Entry> byToken = new HashMap<>();
    private final Map<Value, String> byObject = new IdentityHashMap<>();
    private final ArrayList<HandleValue> pendingFiles = new ArrayList<>();
    private int replyDepth;
    private long serial;

    ValueTable(Context context, Predicate<Component> visible) {
        this.context = context;
        this.visible = visible;
    }

    Map<String, String> wrap(Component owner, Value value) {
        if (owner == null || !visible.test(owner)) {
            if (!byObject.containsKey(value)) release(value);
            throw new IllegalStateException("OC component disconnected");
        }
        String existing = byObject.get(value);
        if (existing != null) {
            if (byToken.get(existing)
                .owner() != owner) throw new IllegalArgumentException("Invalid OC value owner");
            return Collections.singletonMap(KEY, existing);
        }
        if (byToken.size() >= LIMIT) {
            release(value);
            throw new IllegalStateException("Too many OC values");
        }
        String token = UUID.randomUUID()
            .toString();
        byToken.put(token, new Entry(owner, value, ++serial));
        byObject.put(value, token);
        return Collections.singletonMap(KEY, token);
    }

    Entry get(String token) {
        Entry entry = byToken.get(token);
        if (entry == null) throw new IllegalArgumentException("Invalid OC value");
        if (!visible.test(entry.owner())) {
            dispose(token);
            throw new IllegalStateException("OC component disconnected");
        }
        return entry;
    }

    boolean dispose(String token) {
        Entry entry = byToken.remove(token);
        if (entry == null) return false;
        byObject.remove(entry.value());
        release(entry.value());
        return true;
    }

    private void release(Value value) {
        try {
            value.dispose(context);
        } catch (Exception | LinkageError error) {
            OC2.LOG.warn("OC component failed to dispose a value", error);
        }
    }

    int descriptor(HandleValue file) {
        if (replyDepth > 0) pendingFiles.add(file);
        return file.handle();
    }

    Reply beginReply() {
        return new Reply();
    }

    /**
     * A conversion can be part of a batch, and the complete batch still has to fit in the RPC channel.
     * OC owns successful numeric descriptors. Retain the original HandleValue only until the outer reply
     * succeeds so that an undeliverable descriptor can be closed through OC's normal disposal path.
     */
    final class Reply implements RpcCallbacks.PendingReply {

        private final long checkpoint = serial;
        private final int firstFile = pendingFiles.size();
        private boolean committed;

        private Reply() {
            replyDepth++;
        }

        @Override
        public void commit() {
            committed = true;
        }

        @Override
        public void close() {
            try {
                if (!committed) {
                    while (pendingFiles.size() > firstFile) release(pendingFiles.remove(pendingFiles.size() - 1));
                    rollback(checkpoint);
                }
            } finally {
                if (--replyDepth == 0) pendingFiles.clear();
            }
        }
    }

    /** A conversion failure cannot strand tokens which were created for an undeliverable reply. */
    private void rollback(long checkpoint) {
        if (serial == checkpoint) return;
        for (String token : new ArrayList<>(byToken.keySet())) {
            Entry entry = byToken.get(token);
            if (entry != null && entry.serial() > checkpoint) dispose(token);
        }
    }

    void disconnected(Component component) {
        if (byToken.isEmpty()) return;
        for (String token : new ArrayList<>(byToken.keySet())) {
            Entry entry = byToken.get(token);
            if (entry != null && entry.owner() == component) dispose(token);
        }
    }

    void clear() {
        for (String token : new ArrayList<>(byToken.keySet())) dispose(token);
    }

    record Entry(Component owner, Value value, long serial) {}
}
