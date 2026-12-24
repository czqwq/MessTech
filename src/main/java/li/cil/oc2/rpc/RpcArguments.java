/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.lang.reflect.Array;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import net.minecraftforge.common.util.ForgeDirection;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import li.cil.oc2.api.util.RobotOperationSide;
import li.cil.oc2.api.util.Side;

/**
 * Strict inbound data conversion. Guest JSON cannot instantiate arbitrary Java classes, even if a callback
 * accidentally declares one as its argument type. Binary references are indices into a validated payload.
 */
final class RpcArguments {

    private final byte[][] blobs;
    private Gson gson;

    RpcArguments(byte[][] blobs) {
        this.blobs = blobs;
    }

    Gson gson() {
        if (gson == null) gson = RpcTypes.forInvocation(this);
        return gson;
    }

    Object convert(JsonElement value, Type type) {
        if (type instanceof WildcardType wildcard) type = wildcard.getUpperBounds()[0];
        if (type instanceof Class<?>target && JsonElement.class.isAssignableFrom(target) && target.isInstance(value)) {
            return value;
        }
        if (value.isJsonNull()) {
            if (type instanceof Class<?>target && target.isPrimitive()) throw invalid();
            return null;
        }
        if (type == byte[].class) return binary(value);
        if (type instanceof Class<?>target && RpcTypes.readable(target)) {
            try {
                return target.cast(gson().fromJson(value, target));
            } catch (RuntimeException e) {
                throw invalid();
            }
        }
        if (value.isJsonObject()) return object(value.getAsJsonObject(), type);
        if (value.isJsonArray()) return array(value.getAsJsonArray(), type);
        JsonPrimitive scalar = value.getAsJsonPrimitive();
        if (scalar.isBoolean() && (type == boolean.class || type == Boolean.class || type == Object.class)) {
            return scalar.getAsBoolean();
        }
        if (scalar.isString()) return string(scalar.getAsString(), type);
        if (scalar.isNumber()) return number(scalar.getAsBigDecimal(), type);
        throw invalid();
    }

    private Object object(JsonObject object, Type type) {
        if (type == Object.class && object.has("$blob")) return binary(object);
        Type element = Object.class;
        if (type instanceof ParameterizedType generic && generic.getRawType() == Map.class) {
            Type key = generic.getActualTypeArguments()[0];
            if (key != String.class && key != Object.class && !(key instanceof WildcardType)) throw invalid();
            element = generic.getActualTypeArguments()[1];
        } else if (type != Object.class && type != Map.class) {
            // Lua's cjson encodes an empty table as {} even when used as an empty sequence.
            if (object.entrySet()
                .isEmpty()) return array(new JsonArray(), type);
            throw invalid();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            result.put(entry.getKey(), convert(entry.getValue(), element));
        }
        return result;
    }

    private Object array(JsonArray array, Type type) {
        if (type instanceof Class<?>target && target.isArray()) {
            Class<?> component = target.getComponentType();
            Object result = Array.newInstance(component, array.size());
            for (int i = 0; i < array.size(); i++) {
                Array.set(result, i, convert(array.get(i), component));
            }
            return result;
        }
        Type element = Object.class;
        if (type instanceof ParameterizedType generic && generic.getRawType() == List.class) {
            element = generic.getActualTypeArguments()[0];
        } else if (type != Object.class && type != List.class) {
            throw invalid();
        }
        List<Object> result = new ArrayList<>(array.size());
        for (JsonElement entry : array) {
            result.add(convert(entry, element));
        }
        return result;
    }

    private byte[] binary(JsonElement value) {
        if (!value.isJsonObject()) throw invalid();
        JsonObject reference = value.getAsJsonObject();
        if (!reference.has("$blob") || reference.entrySet()
            .size() != 1) throw invalid();
        int index = integer(reference.get("$blob"));
        if (index < 0 || index >= blobs.length) throw invalid();
        return blobs[index];
    }

    private static Object string(String text, Type type) {
        if (type == Object.class || type == String.class) return text;
        if (type == UUID.class) return uuid(text);
        if (type == RpcSide.class) return RpcSide.byName(text);
        if (type == Side.class) return Side.valueOf(
            RpcSide.byName(text)
                .name());
        if (type == RobotOperationSide.class) return RobotOperationSide.valueOf(
            RpcSide.byName(text)
                .name());
        if (type == ForgeDirection.class) {
            ForgeDirection direction = ForgeDirection.valueOf(text.toUpperCase(Locale.ROOT));
            if (direction == ForgeDirection.UNKNOWN) throw invalid();
            return direction;
        }
        if (type instanceof Class<?>target && target.isEnum()) {
            for (Object constant : target.getEnumConstants()) {
                if (((Enum<?>) constant).name()
                    .equalsIgnoreCase(text)) return constant;
            }
        }
        throw invalid();
    }

    static UUID uuid(String text) {
        if (text.length() != 36) throw invalid();
        UUID uuid = UUID.fromString(text);
        if (!uuid.toString()
            .equalsIgnoreCase(text)) throw invalid();
        return uuid;
    }

    static int integer(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()
            || !element.getAsJsonPrimitive()
                .isNumber())
            throw invalid();
        return element.getAsBigDecimal()
            .intValueExact();
    }

    private static Object number(BigDecimal number, Type type) {
        if (type == Object.class || type == Number.class) {
            if (number.stripTrailingZeros()
                .scale() <= 0) return number.longValueExact();
            type = Double.class;
        }
        if (type == int.class || type == Integer.class) return number.intValueExact();
        if (type == long.class || type == Long.class) return number.longValueExact();
        if (type == byte.class || type == Byte.class) return number.byteValueExact();
        if (type == short.class || type == Short.class) return number.shortValueExact();
        if (type == double.class || type == Double.class) {
            double value = number.doubleValue();
            if (Double.isFinite(value)) return value;
        }
        if (type == float.class || type == Float.class) {
            float value = number.floatValue();
            if (Float.isFinite(value)) return value;
        }
        if (type == RpcSide.class) return RpcSide.byIndex(number.intValueExact());
        if (type == Side.class) return Side.byIndex(number.intValueExact());
        if (type == RobotOperationSide.class) return RobotOperationSide.byIndex(number.intValueExact());
        if (type == ForgeDirection.class) {
            ForgeDirection direction = ForgeDirection.getOrientation(number.intValueExact());
            if (direction != ForgeDirection.UNKNOWN) return direction;
        }
        throw invalid();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("invalid parameter signature");
    }
}
