/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import java.lang.reflect.Array;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;

import li.cil.oc.api.machine.Value;
import li.cil.oc.api.network.Component;
import li.cil.oc.server.component.HandleValue;
import li.cil.oc.server.driver.Registry;
import scala.Tuple2;

/** Bounded conversion between OC's callback values and OC2 RPC. No host objects cross the RPC boundary. */
final class OCValues {

    static final int MAX_ARGS = 64;
    private static final int MAX_ENTRIES = 4096;
    private static final int MAX_DEPTH = 12;

    private final ValueTable table;
    private final Component owner;
    private final boolean toNative;
    private int remaining;
    private int entries;

    private OCValues(ValueTable table, Component owner, boolean toNative, int bytes) {
        this.table = table;
        this.owner = owner;
        this.toNative = toNative;
        remaining = bytes;
    }

    static Object[] arguments(ValueTable table, Object[] args) {
        if (args == null || args.length > MAX_ARGS) throw new IllegalArgumentException("Invalid OC arguments");
        return new OCValues(table, null, true, 256 * 1024).array(args, 0);
    }

    static Object[] results(ValueTable table, Component owner, Object[] values) {
        if (values == null) return new Object[0];
        try (ValueTable.Reply reply = table == null ? null : table.beginReply()) {
            Object[] result = new OCValues(table, owner, false, 256 * 1024).array(values, 0);
            if (reply != null) reply.commit();
            return result;
        }
    }

    static Object[] signal(Object[] args) {
        return new OCValues(null, null, false, 16 * 1024).array(args, 0);
    }

    static Object[] packet(Object[] data) {
        if (data == null || data.length > MAX_ARGS) throw new IllegalArgumentException("Invalid OC packet");
        for (Object value : data) {
            if (value != null && !(value instanceof String)
                && !(value instanceof Boolean)
                && !(value instanceof Number)
                && !(value instanceof byte[])) throw new IllegalArgumentException("Invalid OC packet field");
        }
        return signal(data);
    }

    private void charge(int bytes) {
        if (bytes < 0 || bytes > remaining || ++entries > MAX_ENTRIES) throw tooLarge();
        remaining -= bytes;
    }

    private static IllegalArgumentException tooLarge() {
        return new IllegalArgumentException("OC value too large or deeply nested");
    }

    private Object[] array(Object values, int depth) {
        int length = Array.getLength(values);
        if (length > MAX_ENTRIES - entries) throw tooLarge();
        Object[] converted = new Object[length];
        for (int i = 0; i < length; i++) converted[i] = convert(Array.get(values, i), depth + 1);
        return converted;
    }

    private Object convert(Object value, int depth) {
        if (depth > MAX_DEPTH) throw tooLarge();
        charge(1);
        if (value == null || value instanceof Boolean) return value;
        if (value == scala.None$.MODULE$ || value == scala.runtime.BoxedUnit.UNIT) return null;
        if (value instanceof Character c) {
            // OC Keyboard sends Character. Machine.convertArg delivers its numeric code to key_down/key_up.
            if (!toNative && owner == null) return (int) c;
            return c.toString();
        }
        if (value instanceof String s) {
            charge(s.length() * 2);
            return s;
        }
        if (value instanceof byte[]bytes) {
            charge(bytes.length);
            return bytes.clone();
        }
        if (value instanceof Number number) {
            if (!Double.isFinite(number.doubleValue())) throw new IllegalArgumentException("Non-finite OC number");
            if (number instanceof Integer || number instanceof Long
                || number instanceof Short
                || number instanceof Byte
                || number instanceof Double
                || number instanceof Float) return number;
            return number.doubleValue();
        }
        if (value instanceof Map<?, ?>map) {
            if (toNative && map.containsKey(ValueTable.KEY)) {
                if (table == null || map.size() != 1 || !(map.get(ValueTable.KEY) instanceof String token)) {
                    throw new IllegalArgumentException("Invalid OC value");
                }
                return table.get(token)
                    .value();
            }
            Map<Object, Object> converted = toNative ? new LuaTable() : new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                converted.put(key(entry.getKey()), convert(entry.getValue(), depth + 1));
            }
            return converted;
        }
        // OC 1.7.10's driver registry returns Scala maps even for many Java adapter callbacks.
        if (!toNative && value instanceof scala.collection.Map<?, ?>map) {
            Map<Object, Object> converted = new LinkedHashMap<>();
            scala.collection.Iterator<?> iterator = map.iterator();
            while (iterator.hasNext()) {
                Tuple2<?, ?> pair = (Tuple2<?, ?>) iterator.next();
                converted.put(key(pair._1()), convert(pair._2(), depth + 1));
            }
            return converted;
        }
        if (value instanceof List<?>list) {
            if (list.size() > MAX_ENTRIES - entries) throw tooLarge();
            if (!toNative) return array(list.toArray(), depth);
            Map<Object, Object> converted = new LuaTable();
            int index = 1;
            for (Object item : list) converted.put(index++, convert(item, depth + 1));
            return converted;
        }
        if (value.getClass()
            .isArray()) {
            if (!toNative) return array(value, depth);
            // A nested Java array is a Lua table on the wire. OC's ArgumentsImpl accepts only maps
            // for checkTable(), including when a native result is passed straight to another driver.
            int length = Array.getLength(value);
            if (length > MAX_ENTRIES - entries) throw tooLarge();
            Map<Object, Object> converted = new LuaTable();
            for (int i = 0; i < length; i++) converted.put(i + 1, convert(Array.get(value, i), depth + 1));
            return converted;
        }
        // OC's filesystem accepts numeric descriptors and checks their owner against Context.node().address().
        if (owner != null && value instanceof HandleValue file) {
            return table == null ? file.handle() : table.descriptor(file);
        }
        if (table != null && owner != null && value instanceof Value opaque) {
            charge(64);
            return table.wrap(owner, opaque);
        }
        if (!toNative && value instanceof NBTTagCompound tag) {
            return convert(Registry.convert(new Object[] { tag })[0], depth + 1);
        }
        throw new IllegalArgumentException("Unsupported OC value");
    }

    private Object key(Object raw) {
        String key;
        if (raw instanceof Number n && n.doubleValue() == n.longValue()) key = Long.toString(n.longValue());
        else if (raw instanceof String || raw instanceof Number || raw instanceof Boolean) key = raw.toString();
        else throw new IllegalArgumentException("Unsupported OC table key");
        if ("$blob".equals(key) || ValueTable.KEY.equals(key))
            throw new IllegalArgumentException("Reserved OC2 table key");
        charge(key.length() * 2);
        // Redstone tables and other indexed maps use Lua's numeric keys in native OC.
        if (toNative && !key.isEmpty()
            && key.length() <= 11
            && (Character.isDigit(key.charAt(0)) || key.charAt(0) == '-')) {
            try {
                int n = Integer.parseInt(key);
                if (key.equals(Integer.toString(n))) return n;
            } catch (NumberFormatException ignored) {
                // A label beginning with a digit stays a string.
            }
        }
        return key;
    }

    /** Some Java drivers index by Integer, while other drivers use a Lua number (Double). */
    private static final class LuaTable extends LinkedHashMap<Object, Object> {

        private static final long serialVersionUID = 1L;

        private static Object normalize(Object key) {
            if (key instanceof Number n && n.doubleValue() == n.intValue()) return n.intValue();
            return key;
        }

        @Override
        public Object get(Object key) {
            return super.get(normalize(key));
        }

        @Override
        public boolean containsKey(Object key) {
            return super.containsKey(normalize(key));
        }
    }
}
