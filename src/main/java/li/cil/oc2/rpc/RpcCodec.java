/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.CRC32;

import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import li.cil.oc2.device.world.WorldDevices;

/** The JSON and binary representation consumed by OC2's OpenOS II, Lua and MicroPython device libraries. */
final class RpcCodec {

    static final int MAX_REQUEST = 4 * 1024;
    static final int MAX_REPLY = 256 * 1024;
    static final int MAX_PAYLOAD = 512 * 1024;
    static final int MAX_EVENTS = 8 * 1024;
    static final String TOO_LARGE = "message too large";
    static final String MALFORMED = "malformed message";

    private static final String MISMATCH = "payload does not match its description";
    private static final String CORRUPT = "payload failed its checksum";
    private static final byte[][] EMPTY = new byte[0][];
    private static final int MAX_DEPTH = 32;

    private RpcCodec() {}

    static JsonObject parse(byte[] bytes, int length) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                .decode(ByteBuffer.wrap(bytes, 0, length))
                .toString();
            JsonReader input = new JsonReader(new StringReader(text));
            input.setLenient(false);
            JsonElement value = read(input, 0);
            if (!value.isJsonObject() || input.peek() != JsonToken.END_DOCUMENT) throw new RpcException(MALFORMED);
            return value.getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            throw new RpcException(MALFORMED);
        }
    }

    // A recursive JsonParser without a depth limit would let an untrusted guest exhaust the host's stack.
    private static JsonElement read(JsonReader input, int depth) throws IOException {
        if (depth > MAX_DEPTH + 3) throw new RpcException(MALFORMED);
        switch (input.peek()) {
            case BEGIN_OBJECT -> {
                input.beginObject();
                JsonObject result = new JsonObject();
                while (input.hasNext()) {
                    String name = input.nextName();
                    if (result.has(name)) throw new RpcException(MALFORMED);
                    result.add(name, read(input, depth + 1));
                }
                input.endObject();
                return result;
            }
            case BEGIN_ARRAY -> {
                input.beginArray();
                JsonArray result = new JsonArray();
                while (input.hasNext()) {
                    result.add(read(input, depth + 1));
                }
                input.endArray();
                return result;
            }
            case NULL -> {
                input.nextNull();
                return JsonNull.INSTANCE;
            }
            case BOOLEAN -> {
                return new JsonPrimitive(input.nextBoolean());
            }
            case NUMBER -> {
                String literal = input.nextString();
                if (literal.length() > 64) throw new RpcException(MALFORMED);
                BigDecimal value = new BigDecimal(literal);
                if (value.scale() < -512 || value.scale() > 512) throw new RpcException(MALFORMED);
                return new JsonPrimitive(value);
            }
            case STRING -> {
                return new JsonPrimitive(input.nextString());
            }
            default -> throw new RpcException(MALFORMED);
        }
    }

    static String string(JsonObject object, String key) {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonPrimitive()
            || !element.getAsJsonPrimitive()
                .isString()) {
            throw new RpcException(MALFORMED);
        }
        return element.getAsString();
    }

    static JsonArray parameters(JsonObject invocation) {
        JsonElement value = invocation.get("parameters");
        if (value == null || value.isJsonNull()) return new JsonArray();
        // Empty parameter tables from cjson may be encoded as empty objects.
        if (value.isJsonObject() && value.getAsJsonObject()
            .entrySet()
            .isEmpty()) return new JsonArray();
        if (!value.isJsonArray()) throw new RpcException(MALFORMED);
        return value.getAsJsonArray();
    }

    static byte[][] unpack(JsonObject request, String type, byte[] payload, int count) {
        JsonElement value = request.get("blobs");
        if (value == null || value.isJsonNull()) return EMPTY;
        if (!value.isJsonArray()) throw new RpcException(MALFORMED);
        JsonArray descriptors = value.getAsJsonArray();
        if (descriptors.size() == 0) return EMPTY;
        if (!"invoke".equals(type)) throw new RpcException(MALFORMED);
        if (count < 0) throw new RpcException(MISMATCH);
        byte[][] blobs = new byte[descriptors.size()][];
        int offset = 0;
        for (int i = 0; i < blobs.length; i++) {
            JsonObject descriptor = descriptors.get(i)
                .getAsJsonObject();
            int length = RpcArguments.integer(descriptor.get("length"));
            if (length < 0 || length > count - offset) throw new RpcException(MISMATCH);
            JsonElement checksum = descriptor.get("checksum");
            if (checksum == null || !checksum.isJsonPrimitive()
                || !checksum.getAsJsonPrimitive()
                    .isNumber()) {
                throw new RpcException(MALFORMED);
            }
            blobs[i] = Arrays.copyOfRange(payload, offset, offset + length);
            if (checksum(blobs[i]) != checksum.getAsBigDecimal()
                .longValueExact()) {
                throw new RpcException(CORRUPT);
            }
            offset += length;
        }
        if (offset != count) throw new RpcException(MISMATCH);
        return blobs;
    }

    static long checksum(byte[] bytes) {
        CRC32 crc = new CRC32();
        crc.update(bytes);
        return crc.getValue();
    }

    static Packet encode(String type, int id, int generation, UUID deviceId, Object data, boolean event) {
        try {
            return new Encoder(event ? MAX_EVENTS : MAX_REPLY, !event && "result".equals(type))
                .encode(type, id, generation, deviceId, data);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    record Packet(byte[] frame, byte[] payload) {}

    /** Only explicit data types can cross the boundary. Never ask Gson to reflect into a mod or game object. */
    private static final class Encoder {

        private final StringWriter text = new StringWriter();
        private final JsonWriter writer = new JsonWriter(text);
        private final Map<byte[], Integer> indices = new IdentityHashMap<>();
        private final List<byte[]> blobs = new ArrayList<>();
        private final int limit;
        private final boolean allowBinary;
        private int payloadSize;

        Encoder(int limit, boolean allowBinary) {
            this.limit = limit;
            this.allowBinary = allowBinary;
        }

        Packet encode(String type, int id, int generation, UUID deviceId, Object data) throws IOException {
            writer.beginObject();
            writer.name("type")
                .value(bounded(type));
            writer.name("id")
                .value(id);
            writer.name("gen")
                .value(generation);
            if (deviceId != null) writer.name("deviceId")
                .value(deviceId.toString());
            if (data != null) {
                writer.name("data");
                write(data, 0);
            }
            byte[] payload = null;
            if (!blobs.isEmpty()) {
                payload = new byte[payloadSize];
                int offset = 0;
                writer.name("blobs")
                    .beginArray();
                for (byte[] bytes : blobs) {
                    checkSize();
                    System.arraycopy(bytes, 0, payload, offset, bytes.length);
                    writer.beginObject();
                    writer.name("length")
                        .value(bytes.length);
                    writer.name("checksum")
                        .value(checksum(bytes));
                    writer.endObject();
                    offset += bytes.length;
                }
                writer.endArray();
            }
            writer.endObject();
            writer.close();
            checkSize();
            byte[] json = text.toString()
                .getBytes(StandardCharsets.UTF_8);
            if (json.length > limit) throw new RpcException(TOO_LARGE);
            // A leading NUL lets the guest discard an incomplete frame after a reset.
            byte[] frame = new byte[json.length + 2];
            System.arraycopy(json, 0, frame, 1, json.length);
            return new Packet(frame, payload);
        }

        private void write(Object value, int depth) throws IOException {
            if (depth > MAX_DEPTH) throw new RpcException("result is nested too deeply");
            checkSize();
            if (value == null || value instanceof JsonNull) {
                writer.nullValue();
            } else if (value instanceof JsonPrimitive primitive) {
                if (primitive.isBoolean()) writer.value(primitive.getAsBoolean());
                else if (primitive.isNumber()) writeNumber(primitive.getAsNumber());
                else writer.value(bounded(primitive.getAsString()));
            } else if (value instanceof JsonObject object) {
                writeMap(object.entrySet(), depth);
            } else if (value instanceof JsonArray array) {
                writeList(array, depth);
            } else if (value instanceof String string) {
                writer.value(bounded(string));
            } else if (value instanceof Number number) {
                writeNumber(number);
            } else if (value instanceof Boolean flag) {
                writer.value(flag.booleanValue());
            } else if (value instanceof UUID uuid) {
                writer.value(uuid.toString());
            } else if (value instanceof ItemStack item) {
                write(WorldDevices.item(item), depth);
            } else if (value instanceof FluidStack fluid) {
                write(WorldDevices.fluid(fluid), depth);
            } else if (RpcTypes.writable(value.getClass())) {
                write(RpcTypes.encode(value), depth + 1);
            } else if (value instanceof ForgeDirection || value instanceof RpcSide) {
                writer.value(
                    ((Enum<?>) value).name()
                        .toLowerCase(Locale.ROOT));
            } else if (value instanceof Enum<?>entry) {
                writer.value(entry.name());
            } else if (value instanceof byte[]bytes) {
                writeBinary(bytes);
            } else if (value instanceof Map<?, ?>map) {
                writeMap(map.entrySet(), depth);
            } else if (value instanceof List<?>list) {
                writeList(list, depth);
            } else if (value.getClass()
                .isArray()) {
                    writer.beginArray();
                    for (int i = 0; i < Array.getLength(value); i++) {
                        write(Array.get(value, i), depth + 1);
                    }
                    writer.endArray();
                } else {
                    throw new RpcException("unsupported result type");
                }
        }

        private void writeList(Iterable<?> values, int depth) throws IOException {
            writer.beginArray();
            for (Object value : values) {
                write(value, depth + 1);
            }
            writer.endArray();
        }

        private void writeMap(Iterable<? extends Map.Entry<?, ?>> entries, int depth) throws IOException {
            writer.beginObject();
            for (Map.Entry<?, ?> entry : entries) {
                if (!(entry.getKey() instanceof String key)) throw new RpcException("expected string key");
                writer.name(bounded(key));
                write(entry.getValue(), depth + 1);
            }
            writer.endObject();
        }

        private void writeNumber(Number value) throws IOException {
            if (!Double.isFinite(value.doubleValue())) throw new RpcException("non-finite result");
            writer.value(value);
        }

        private void writeBinary(byte[] data) throws IOException {
            if (!allowBinary) throw new RpcException("events cannot carry binary data (byte[])");
            Integer index = indices.get(data);
            if (index == null) {
                if (data.length > MAX_PAYLOAD - payloadSize) {
                    throw new RpcException("payload is larger than the channel allows");
                }
                index = blobs.size();
                indices.put(data, index);
                blobs.add(data);
                payloadSize += data.length;
            }
            writer.beginObject()
                .name("$blob")
                .value(index.longValue())
                .endObject();
        }

        private String bounded(String value) {
            if (value.length() > limit) throw new RpcException(TOO_LARGE);
            return value;
        }

        private void checkSize() {
            if (text.getBuffer()
                .length() > limit) throw new RpcException(TOO_LARGE);
        }
    }
}
