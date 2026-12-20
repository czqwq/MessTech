/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.lang.reflect.Array;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import li.cil.oc2.api.bus.device.object.Callback;
import li.cil.oc2.api.bus.device.object.Parameter;

/** An immutable, explicit allowlist. Neither discovery nor dispatch looks up a Java method by guest-supplied name. */
final class RpcCallbacks {

    private static final ClassValue<List<RpcCallbacks>> BY_CLASS = new ClassValue<>() {

        @Override
        protected List<RpcCallbacks> computeValue(Class<?> type) {
            List<RpcCallbacks> callbacks = new ArrayList<>();
            for (Method method : type.getMethods()) {
                if (Modifier.isStatic(method.getModifiers()) || method.isBridge() || method.isSynthetic()) continue;
                RpcMethod annotation = method.getAnnotation(RpcMethod.class);
                Callback external = method.getAnnotation(Callback.class);
                if (annotation != null || external != null)
                    callbacks.add(new RpcCallbacks(method, annotation, external));
            }
            // Reflection order is unspecified. Prefer concrete signatures over Object and variadic fallback methods.
            callbacks.sort(
                Comparator.comparing((RpcCallbacks callback) -> callback.name)
                    .thenComparingInt(callback -> callback.priority)
                    .thenComparing(callback -> callback.method.toGenericString()));
            return Collections.unmodifiableList(callbacks);
        }
    };

    private final Method method;
    private final String name;
    private final Type[] types;
    private final int injected;
    private final int priority;
    private final int energy;
    private final JsonObject description;

    private RpcCallbacks(Method method, RpcMethod annotation, Callback external) {
        this.method = method;
        if (!Modifier.isPublic(
            method.getDeclaringClass()
                .getModifiers())) {
            // Callback objects can be private nested classes. The annotated method itself must be public.
            method.setAccessible(true);
        }
        String explicitName = annotation != null ? annotation.value() : external.name();
        name = explicitName.isEmpty() ? method.getName() : explicitName;
        energy = annotation != null ? annotation.energy() : external.energy();
        if (energy < 0 || (energy > 0 && annotation == null && !external.synchronize())) {
            throw new IllegalArgumentException("Invalid RPC energy cost for " + method);
        }
        types = method.getGenericParameterTypes();
        injected = types.length > 0 && types[0] == RpcContext.class ? 1 : 0;
        int penalty = method.isVarArgs() ? 1000 : 0;
        for (Type type : types) {
            if (type == Object.class) penalty += 2;
            if (type == JsonElement.class) penalty++;
        }
        priority = penalty;

        description = new JsonObject();
        description.addProperty("name", name);
        description.addProperty(
            "returnType",
            method.getReturnType()
                .getSimpleName());
        String documentation = annotation != null ? annotation.description() : external.description();
        String returns = annotation != null ? annotation.returnValueDescription() : external.returnValueDescription();
        if (!documentation.isEmpty()) description.addProperty("description", documentation);
        if (!returns.isEmpty()) description.addProperty("returnValueDescription", returns);
        JsonArray parameters = new JsonArray();
        String[] names = annotation != null ? annotation.parameters() : new String[0];
        Class<?>[] classes = method.getParameterTypes();
        java.lang.reflect.Parameter[] declared = method.getParameters();
        for (int i = injected; i < classes.length; i++) {
            JsonObject parameter = new JsonObject();
            parameter.addProperty("type", classes[i].getSimpleName());
            Parameter info = declared[i].getAnnotation(Parameter.class);
            if (info != null) {
                parameter.addProperty("name", info.value());
                if (!info.description()
                    .isEmpty()) parameter.addProperty("description", info.description());
                if (info.optional()) parameter.addProperty("optional", true);
            } else if (i - injected < names.length) parameter.addProperty("name", names[i - injected]);
            else if (method.isVarArgs() && i == classes.length - 1) parameter.addProperty("name", "...");
            parameters.add(parameter);
        }
        description.add("parameters", parameters);
    }

    static List<RpcCallbacks> of(RpcDevice device) {
        return BY_CLASS.get(
            device.callbacks()
                .getClass());
    }

    static JsonArray describe(List<RpcDevice> devices) {
        JsonArray result = new JsonArray();
        for (RpcDevice device : devices) {
            for (RpcCallbacks callback : of(device)) {
                result.add(callback.description);
            }
        }
        return result;
    }

    static Object invoke(List<RpcDevice> devices, Map<RpcDevice, RpcContext> contexts, String name,
        JsonArray parameters, byte[][] blobs) throws ReflectiveOperationException {
        RpcArguments arguments = new RpcArguments(blobs);
        boolean found = false;
        for (RpcDevice device : devices) {
            for (RpcCallbacks callback : of(device)) {
                if (!callback.name.equals(name)) continue;
                found = true;
                Object[] values;
                try {
                    values = callback.arguments(contexts.get(device), arguments, parameters);
                } catch (IllegalArgumentException | ArithmeticException e) {
                    // This overload does not match. Callback errors must never cause an invocation to be retried.
                    continue;
                }
                if (values != null) {
                    if (!device.canAccess()) throw new RpcException("target is unloaded or protected");
                    if (callback.energy > 0 && !contexts.get(device)
                        .consumeEnergy(callback.energy)) {
                        throw new RpcException("not enough energy");
                    }
                    return callback.call(device.callbacks(), values);
                }
            }
        }
        throw new RpcException(found ? "invalid parameter signature" : "unknown method");
    }

    private Object[] arguments(RpcContext context, RpcArguments arguments, JsonArray parameters) {
        int fixed = types.length - injected - (method.isVarArgs() ? 1 : 0);
        if (parameters.size() < fixed || (!method.isVarArgs() && parameters.size() != fixed)) return null;
        Object[] values = new Object[types.length];
        if (injected != 0) values[0] = context;
        for (int i = 0; i < fixed; i++) {
            values[i + injected] = arguments.convert(parameters.get(i), types[i + injected]);
        }
        if (method.isVarArgs()) {
            Class<?> component = method.getParameterTypes()[types.length - 1].getComponentType();
            Object tail = Array.newInstance(component, parameters.size() - fixed);
            for (int i = fixed; i < parameters.size(); i++) {
                Array.set(tail, i - fixed, arguments.convert(parameters.get(i), component));
            }
            values[types.length - 1] = tail;
        }
        return values;
    }

    private Object call(Object target, Object[] values) throws ReflectiveOperationException {
        try {
            return method.invoke(target, values);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IllegalArgumentException || cause instanceof IllegalStateException) {
                String message = cause.getMessage();
                throw new RpcException(
                    message == null ? cause.getClass()
                        .getSimpleName() : message);
            }
            if (cause instanceof VirtualMachineError fatal) throw fatal;
            if (cause instanceof ThreadDeath killed) throw killed;
            throw e;
        }
    }
}
