/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;

/** Typed, paged MLAPI data. A large return value must never make the caller repeat a mutating operation. */
final class IOReply {

    private static final int CHUNK_SIZE = IOCallback.MAX_DATA_SIZE - 4;
    private static final byte[] EMPTY = new byte[0];

    private byte[] bytes = EMPTY;
    private int position;

    void clear() {
        bytes = EMPTY;
        position = 0;
    }

    void begin(Object[] result, IOOutputStream out) throws IOException {
        clear();
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        write(new IOOutputStream(encoded), result);
        bytes = encoded.toByteArray();
        next(out);
    }

    void next(IOOutputStream out) throws IOException {
        int count = Math.min(CHUNK_SIZE, bytes.length - position);
        out.writeU32(bytes.length - position - count);
        out.write(bytes, position, count);
        position += count;
        if (position == bytes.length) clear();
    }

    static Object[] arguments(IOInputStream input) throws IOException {
        List<Object> args = new ArrayList<>();
        for (int type = input.read(); type >= 0; type = input.read()) {
            if (args.size() == OCValues.MAX_ARGS) throw new IllegalArgumentException("Too many OC arguments");
            args.add(read(input, type, 0, IOCallback.MAX_DATA_SIZE));
        }
        return args.toArray();
    }

    static Object read(IOInputStream input, int type, int depth, int maxLength) throws IOException {
        if (depth > 12) throw new IllegalArgumentException("OC table too deep");
        switch (type) {
            case 0:
                return null;
            case 1:
                return false;
            case 2:
                return true;
            case 3:
                return (int) input.readU32();
            case 4:
                return Double.longBitsToDouble(input.readU32() | (input.readU32() << 32));
            case 5:
            case 6:
                long length = input.readU32();
                if (length > maxLength) throw new IllegalArgumentException("Invalid OC string length");
                byte[] data = new byte[(int) length];
                for (int i = 0; i < data.length; i++) data[i] = (byte) input.readU8();
                return type == 5 ? new String(data, StandardCharsets.UTF_8) : data;
            case 7:
                int count = input.readU16();
                List<Object> array = new ArrayList<>();
                for (int i = 0; i < count; i++) array.add(read(input, input.readU8(), depth + 1, maxLength));
                return array;
            case 8:
                int entries = input.readU16();
                Map<String, Object> table = new LinkedHashMap<>();
                for (int i = 0; i < entries; i++) {
                    if (!(read(input, input.readU8(), depth + 1, maxLength) instanceof String key)) {
                        throw new IllegalArgumentException("Invalid OC table key");
                    }
                    table.put(key, read(input, input.readU8(), depth + 1, maxLength));
                }
                return table;
            case 9:
                return input.readU32() | (input.readU32() << 32);
            default:
                throw new IllegalArgumentException("Invalid OC argument type");
        }
    }

    static void write(IOOutputStream out, Object value) throws IOException {
        if (value == null) out.writeU8(0);
        else if (value instanceof Boolean bool) out.writeU8(bool ? 2 : 1);
        else if (value instanceof Float || value instanceof Double || value instanceof Long) {
            out.writeU8(value instanceof Long ? 9 : 4);
            long bits = value instanceof Long l ? l : Double.doubleToRawLongBits(((Number) value).doubleValue());
            out.writeU32(bits);
            out.writeU32(bits >>> 32);
        } else if (value instanceof Number n) {
            out.writeU8(3);
            out.writeU32(n.intValue());
        } else if (value instanceof String || value instanceof byte[]) {
            out.writeU8(value instanceof String ? 5 : 6);
            byte[] data = value instanceof String text ? text.getBytes(StandardCharsets.UTF_8) : (byte[]) value;
            out.writeU32(data.length);
            out.write(data);
        } else if (value instanceof Object[]array) {
            out.writeU8(7);
            out.writeU16(array.length);
            for (Object item : array) write(out, item);
        } else if (value instanceof Map<?, ?>map) {
            out.writeU8(8);
            out.writeU16(map.size());
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                write(out, entry.getKey());
                write(out, entry.getValue());
            }
        } else throw new IllegalArgumentException("Unsupported OC data");
    }
}
