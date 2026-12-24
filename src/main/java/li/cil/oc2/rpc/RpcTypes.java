/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import com.google.gson.TypeAdapter;

import li.cil.oc2.api.bus.device.rpc.RPCTypeAdapter;
import li.cil.oc2.api.util.RobotOperationSide;
import li.cil.oc2.api.util.Side;
import li.cil.oc2.device.world.WorldDevices;

/** Exact class registrations only. An absent read or write adapter never falls back to Gson reflection. */
public final class RpcTypes {

    private static volatile RpcTypes current = new RpcTypes(Map.of());
    private final Map<Class<?>, Object> adapters;
    private final Gson gson;

    private RpcTypes(Map<Class<?>, Object> adapters) {
        this.adapters = adapters;
        this.gson = builder().create();
    }

    public static synchronized void register(RPCTypeAdapter entry) {
        Class<?> type = Objects.requireNonNull(entry.type(), "type");
        Object adapter = Objects.requireNonNull(entry.typeAdapter(), "typeAdapter");
        if (!(adapter instanceof JsonSerializer<?> || adapter instanceof JsonDeserializer<?>
            || adapter instanceof TypeAdapter<?>)) {
            throw new IllegalArgumentException("Expected a JSON serializer, deserializer or type adapter");
        }
        if (type.isPrimitive() || type.isArray()
            || type == Object.class
            || type == String.class
            || type == Boolean.class
            || Number.class.isAssignableFrom(type)
            || JsonElement.class.isAssignableFrom(type)
            || type == ForgeDirection.class
            || type == RpcSide.class
            || type == Side.class
            || type == RobotOperationSide.class
            || type == java.util.UUID.class
            || ItemStack.class.isAssignableFrom(type)
            || FluidStack.class.isAssignableFrom(type)
            || NBTBase.class.isAssignableFrom(type)) {
            throw new IllegalArgumentException("Unsupported OC2 adapter type " + type.getName());
        }
        Map<Class<?>, Object> next = new HashMap<>(current.adapters);
        if (next.putIfAbsent(type, adapter) != null) {
            throw new IllegalArgumentException("Duplicate OC2 type adapter " + type.getName());
        }
        current = new RpcTypes(next);
    }

    private GsonBuilder builder() {
        GsonBuilder builder = new GsonBuilder();
        adapters.forEach(builder::registerTypeAdapter);
        builder.registerTypeHierarchyAdapter(
            ItemStack.class,
            (JsonSerializer<ItemStack>) (stack, type, context) -> context.serialize(WorldDevices.item(stack)));
        builder.registerTypeHierarchyAdapter(
            FluidStack.class,
            (JsonSerializer<FluidStack>) (stack, type, context) -> context.serialize(WorldDevices.fluid(stack)));
        builder.registerTypeHierarchyAdapter(
            NBTBase.class,
            (JsonSerializer<NBTBase>) (tag, type, context) -> {
                throw new JsonParseException("Raw NBT is not an RPC value");
            });
        builder.registerTypeAdapter(
            ForgeDirection.class,
            (JsonSerializer<ForgeDirection>) (side, type, context) -> new JsonPrimitive(
                side.name()
                    .toLowerCase(java.util.Locale.ROOT)));
        return builder;
    }

    /** A custom device can explicitly use its invocation's Gson. Blob references resolve only on this call. */
    static Gson forInvocation(RpcArguments arguments) {
        GsonBuilder builder = current.builder();
        JsonDeserializer<Object> special = (json, type, context) -> {
            try {
                return arguments.convert(json, type);
            } catch (IllegalArgumentException | ArithmeticException e) {
                throw new JsonParseException("invalid parameter signature");
            }
        };
        builder.registerTypeAdapter(byte[].class, special);
        builder.registerTypeAdapter(Side.class, special);
        builder.registerTypeAdapter(RobotOperationSide.class, special);
        builder.registerTypeAdapter(RpcSide.class, special);
        builder.registerTypeAdapter(ForgeDirection.class, special);
        return builder.create();
    }

    static boolean readable(Class<?> type) {
        Object adapter = current.adapters.get(type);
        return adapter instanceof JsonDeserializer<?> || adapter instanceof TypeAdapter<?>;
    }

    static boolean writable(Class<?> type) {
        Object adapter = current.adapters.get(type);
        return adapter instanceof JsonSerializer<?> || adapter instanceof TypeAdapter<?>;
    }

    static JsonElement encode(Object value) {
        RpcTypes snapshot = current;
        Object adapter = snapshot.adapters.get(value.getClass());
        if (adapter instanceof JsonSerializer<?> || adapter instanceof TypeAdapter<?>) {
            JsonElement json = snapshot.gson.toJsonTree(value, value.getClass());
            return json == null ? JsonNull.INSTANCE : json;
        }
        throw new RpcException("unsupported result type");
    }
}
