/* SPDX-License-Identifier: MIT */
package li.cil.oc2.media;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import li.cil.oc2.media.MediaImages.Descriptor;

/** Ordered metadata-only pages. Partial transfers never replace the displayed catalog. */
final class MediaCatalog {

    // At most 256 ASCII bytes of id, 128 UTF-16 code units of name, one dye name and fixed fields per entry.
    static final int PAGE_SIZE = 32;
    static final int MAX_BYTES = 24 * 1024;
    private static final Pattern ID = Pattern
        .compile("[a-z0-9._-]+:block_devices/(hdd|flash|floppy)/[a-z0-9._/-]+\\.bin");
    private final Map<String, Descriptor> pending = new LinkedHashMap<>();
    private int expected;

    static byte[] encode(List<Descriptor> entries, int offset) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeShort(entries.size());
            output.writeShort(offset);
            for (int i = offset; i < Math.min(offset + PAGE_SIZE, entries.size()); i++) {
                Descriptor entry = entries.get(i);
                output.writeUTF(entry.id);
                output.writeUTF(entry.name);
                output.writeUTF(entry.color);
                output.writeInt(entry.size);
                output.writeBoolean(entry.fromPack);
            }
        }
        return bytes.toByteArray();
    }

    Map<String, Descriptor> decode(byte[] page) throws IOException {
        if (page.length > MAX_BYTES) throw new IOException("Oversized OC2 media page");
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(page))) {
            int total = input.readUnsignedShort();
            int offset = input.readUnsignedShort();
            if (offset == 0) {
                pending.clear();
                expected = total;
            }
            if (total > MediaPacks.MAX_FILES + 5 || total != expected || offset != pending.size() || offset > total) {
                throw new IOException("Invalid OC2 media page sequence");
            }
            for (int i = offset; i < Math.min(offset + PAGE_SIZE, total); i++) {
                String id = input.readUTF();
                String name = input.readUTF();
                String color = input.readUTF();
                int size = input.readInt();
                boolean fromPack = input.readBoolean();
                if (id.length() > 256 || !ID.matcher(id)
                    .matches()
                    || id.contains("/../")
                    || pending.containsKey(id)
                    || name.length() > 128
                    || (!color.isEmpty() && !MediaPacks.COLOR.matcher(color)
                        .matches())
                    || size <= 0
                    || size > MediaImages.capacityLimit(0)) {
                    throw new IOException("Invalid OC2 media descriptor");
                }
                pending.put(id, new Descriptor(id, name, color, size, fromPack, null));
            }
            if (input.read() != -1) throw new IOException("Unexpected bytes after OC2 media page");
            if (pending.size() < total) return null;
            Map<String, Descriptor> result = Collections.unmodifiableMap(new LinkedHashMap<>(pending));
            pending.clear();
            expected = 0;
            return result;
        }
    }
}
