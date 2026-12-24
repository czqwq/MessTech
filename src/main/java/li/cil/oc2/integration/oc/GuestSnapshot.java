/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import net.minecraft.nbt.NBTTagCompound;

import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;

/** Bounded OC state associated with a suspended guest. No callback objects or native handles are serialized here. */
final class GuestSnapshot {

    static final int MAX_SIGNALS = 64;
    private static final int SIGNAL_BYTES = 32 * 1024;
    private static final int KNOWN_BYTES = 16 * 1024;

    private GuestSnapshot() {}

    static void saveSignals(NBTTagCompound tag, ArrayDeque<Object[]> signals) {
        if (signals.isEmpty()) return;
        // Use the same typed encoding as OCBRDG to retain nil slots, byte strings and 64-bit numbers.
        // Only save a complete FIFO prefix. Saving the world must never drain the live queue.
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        IOOutputStream out = new IOOutputStream(bytes);
        int end = 0;
        try {
            for (Object[] event : signals) {
                IOReply.write(out, event);
                if (bytes.size() > SIGNAL_BYTES) break;
                end = bytes.size();
            }
        } catch (IOException | IllegalArgumentException ignored) {
            // An unsupported payload must not prevent a chunk from being saved.
        }
        if (end > 0) tag.setByteArray("signals", Arrays.copyOf(bytes.toByteArray(), end));
    }

    static void restoreSignals(NBTTagCompound tag, ArrayDeque<Object[]> signals) {
        byte[] bytes = tag.getByteArray("signals");
        if (bytes.length == 0 || bytes.length > SIGNAL_BYTES) return;
        IOInputStream input = new IOInputStream(new ByteArrayInputStream(bytes));
        ArrayDeque<Object[]> restored = new ArrayDeque<>();
        try {
            for (int type = input.read(); type >= 0; type = input.read()) {
                if (restored.size() >= MAX_SIGNALS || type != 7) return;
                List<?> event = (List<?>) IOReply.read(input, type, 0, bytes.length);
                if (event.isEmpty() || event.size() > OCValues.MAX_ARGS + 1
                    || !(event.get(0) instanceof String name)
                    || !valid(name)) return;
                Object[] args = OCValues.signal(
                    event.subList(1, event.size())
                        .toArray());
                Object[] copy = new Object[args.length + 1];
                copy[0] = name;
                System.arraycopy(args, 0, copy, 1, args.length);
                restored.addLast(copy);
            }
        } catch (IOException | IllegalArgumentException ignored) {
            return;
        }
        signals.addAll(restored);
    }

    static void saveKnown(NBTTagCompound tag, Map<String, String> known) {
        if (known.isEmpty()) return;
        NBTTagCompound components = new NBTTagCompound();
        int remaining = KNOWN_BYTES;
        for (Map.Entry<String, String> entry : known.entrySet()) {
            String address = entry.getKey();
            String type = entry.getValue();
            if (!valid(address) || !valid(type)) continue;
            remaining -= encodedSize(address, type);
            if (remaining < 0) break;
            components.setString(address, type);
        }
        tag.setTag("known", components);
    }

    static Map<String, String> restoreKnown(NBTTagCompound tag) {
        NBTTagCompound components = tag.getCompoundTag("known");
        Map<String, String> known = new TreeMap<>();
        int remaining = KNOWN_BYTES;
        for (Object key : components.func_150296_c()) {
            if (!(key instanceof String address) || !valid(address) || !components.hasKey(address, 8)) break;
            String type = components.getString(address);
            if (!valid(type)) break;
            remaining -= encodedSize(address, type);
            if (remaining < 0) break;
            known.put(address, type);
        }
        return known;
    }

    private static boolean valid(String text) {
        return text != null && !text.isEmpty() && text.length() <= 128;
    }

    private static int encodedSize(String address, String type) {
        // NBT string tag id, two length fields and the worst-case modified UTF-8 size of each string.
        return 5 + 3 * (address.length() + type.length());
    }
}
