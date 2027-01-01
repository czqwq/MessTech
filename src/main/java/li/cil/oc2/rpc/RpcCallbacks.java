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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import li.cil.oc2.api.bus.device.object.Callback;
import li.cil.oc2.api.bus.device.object.Parameter;
import li.cil.oc2.api.bus.device.rpc.RPCInvocation;
import li.cil.oc2.api.bus.device.rpc.RPCMethod;
import li.cil.oc2.api.bus.device.rpc.RPCMethodGroup;
import li.cil.oc2.api.bus.device.rpc.RPCParameter;

/** An immutable, explicit allowlist. Neither discovery nor dispatch looks up a Java method by guest-supplied name. */
public final class RpcCallbacks {

    /** Devices that allocate guest handles may reclaim them when a reply cannot be encoded. */
    public interface ReplyOwner {

        PendingReply beginReply();
    }

    public interface PendingReply extends AutoCloseable {

        void commit();

        @Override
        void close();
    }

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
    private final boolean publicApi;
    private final boolean synchronizedCall;
    private final RPCParameter[] parameters;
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
        publicApi = external != null;
        synchronizedCall = external == null || external.synchronize();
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
        JsonArray parameterDescriptions = new JsonArray();
        String[] names = annotation != null ? annotation.parameters() : new String[0];
        Class<?>[] classes = method.getParameterTypes();
        java.lang.reflect.Parameter[] declared = method.getParameters();
        parameters = new RPCParameter[classes.length - injected];
        for (int i = injected; i < classes.length; i++) {
            JsonObject parameter = new JsonObject();
            parameter.addProperty("type", classes[i].getSimpleName());
            Parameter info = declared[i].getAnnotation(Parameter.class);
            if (info != null) {
                if (!info.value()
                    .isEmpty()) parameter.addProperty("name", info.value());
                if (!info.description()
                    .isEmpty()) parameter.addProperty("description", info.description());
                if (info.optional()) parameter.addProperty("optional", true);
            } else if (i - injected < names.length) parameter.addProperty("name", names[i - injected]);
            else if (method.isVarArgs() && i == classes.length - 1) parameter.addProperty("name", "...");
            if (!parameter.has("name") && declared[i].isNamePresent()) {
                parameter.addProperty("name", declared[i].getName());
            }
            parameters[i - injected] = new ParameterInfo(classes[i], parameter);
            parameterDescriptions.add(parameter);
        }
        description.add("parameters", parameterDescriptions);
    }

    private record ParameterInfo(Class<?> type, JsonObject info) implements RPCParameter {

        @Override
        public Class<?> getType() {
            return type;
        }

        @Override
        public Optional<String> getName() {
            return field(info, "name");
        }

        @Override
        public Optional<String> getDescription() {
            return field(info, "description");
        }
    }

    private static Optional<String> field(JsonObject description, String key) {
        return description.has(key) ? Optional.of(
            description.get(key)
                .getAsString())
            : Optional.empty();
    }

    public static boolean hasPublicMethods(Class<?> type) {
        for (RpcCallbacks method : BY_CLASS.get(type)) if (method.publicApi) return true;
        return false;
    }

    public static List<RPCMethodGroup> collect(Object target, boolean publicOnly) {
        List<RPCMethodGroup> result = new ArrayList<>();
        for (RpcCallbacks method : BY_CLASS.get(target.getClass())) {
            if (!publicOnly || method.publicApi) result.add(method.new Bound(target));
        }
        return Collections.unmodifiableList(result);
    }

    /** Binding a target never adds it to the metadata cache. */
    private final class Bound implements RPCMethod {

        private final Object target;

        Bound(Object target) {
            this.target = target;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public boolean isSynchronized() {
            return synchronizedCall;
        }

        @Override
        public Class<?> getReturnType() {
            return method.getReturnType();
        }

        @Override
        public RPCParameter[] getParameters() {
            return parameters.clone();
        }

        @Override
        public Optional<String> getDescription() {
            return field(description, "description");
        }

        @Override
        public Optional<String> getReturnValueDescription() {
            return field(description, "returnValueDescription");
        }

        @Override
        public Optional<RPCMethod> findOverload(RPCInvocation invocation) {
            if (invocation instanceof Invocation local) {
                return local.bind(RpcCallbacks.this) == null ? Optional.empty() : Optional.of(this);
            }
            return RPCMethod.super.findOverload(invocation);
        }

        @Override
        public Object invoke(RPCInvocation invocation) throws Throwable {
            Object[] values = invocation instanceof Invocation local ? local.bind(RpcCallbacks.this)
                : invocation.tryDeserializeParameters(parameters)
                    .orElseThrow(IllegalArgumentException::new);
            if (values == null) throw new IllegalArgumentException("invalid parameter signature");
            if (energy > 0 && !invocation.consumeEnergy(energy)) {
                throw new IllegalStateException("not enough energy");
            }
            try {
                return method.invoke(target, values);
            } catch (InvocationTargetException error) {
                throw error.getCause();
            }
        }

        JsonObject signature() {
            return description;
        }
    }

    /** Query an add-on on the server thread once. Only immutable metadata reaches the VM worker. */
    static Map<String, List<RPCMethodGroup>> snapshot(List<RPCMethodGroup> methods, JsonArray result) {
        Map<String, List<RPCMethodGroup>> index = new HashMap<>();
        for (RPCMethodGroup group : methods) {
            String name = group.getName();
            if (name == null || name.isEmpty()) {
                throw new IllegalArgumentException("Missing RPC method name");
            }
            index.computeIfAbsent(name, ignored -> new ArrayList<>())
                .add(group);
            Set<RPCMethod> overloads = group.getOverloads();
            if (overloads.isEmpty()) {
                JsonObject description = new JsonObject();
                description.addProperty("name", name);
                JsonObject variadic = new JsonObject();
                variadic.addProperty("name", "...");
                JsonArray arguments = new JsonArray();
                arguments.add(variadic);
                description.add("parameters", arguments);
                result.add(description);
            }
            for (RPCMethod overload : overloads) {
                if (overload instanceof Bound bound && name.equals(bound.getName())) result.add(bound.signature());
                else result.add(describe(name, overload));
            }
        }
        index.replaceAll((key, entries) -> Collections.unmodifiableList(entries));
        return Collections.unmodifiableMap(index);
    }

    private static JsonObject describe(String name, RPCMethod method) {
        JsonObject result = new JsonObject();
        result.addProperty("name", name);
        result.addProperty(
            "returnType",
            method.getReturnType()
                .getSimpleName());
        method.getDescription()
            .ifPresent(s -> result.addProperty("description", s));
        method.getReturnValueDescription()
            .ifPresent(s -> result.addProperty("returnValueDescription", s));
        JsonArray params = new JsonArray();
        for (RPCParameter param : method.getParameters()) {
            JsonObject info = new JsonObject();
            info.addProperty(
                "type",
                param.getType()
                    .getSimpleName());
            param.getName()
                .ifPresent(s -> info.addProperty("name", s));
            param.getDescription()
                .ifPresent(s -> info.addProperty("description", s));
            params.add(info);
        }
        result.add("parameters", params);
        return result;
    }

    static JsonArray describe(List<RpcDevice> devices) {
        JsonArray result = new JsonArray();
        for (RpcDevice device : devices) result.addAll(device.methodInfo());
        return result;
    }

    @SuppressWarnings("removal")
    static void invoke(List<RpcDevice> devices, Map<RpcDevice, RpcContext> contexts, String name, JsonArray parameters,
        byte[][] blobs, Consumer<Object> respond) throws ReflectiveOperationException {
        boolean found = false;
        for (RpcDevice device : devices) {
            List<RPCMethodGroup> candidates = device.methods()
                .get(name);
            if (candidates == null) continue;
            found = true;
            if (!device.canAccess()) throw new RpcException("target is unloaded or protected");
            Invocation invocation = new Invocation(contexts.get(device), parameters, blobs);
            for (RPCMethodGroup group : candidates) {
                try {
                    Optional<RPCMethod> overload = group.findOverload(invocation);
                    if (overload.isEmpty()) continue;
                    try (PendingReply pending = device.callbacks() instanceof ReplyOwner owner ? owner.beginReply()
                        : null) {
                        respond.accept(invocation.call(overload.get()));
                        if (pending != null) pending.commit();
                    }
                    return;
                } catch (RpcException refusal) {
                    throw refusal;
                } catch (IllegalArgumentException | IllegalStateException e) {
                    // Entering an add-on is a one-shot operation. Never try another method after a failure.
                    throw new RpcException(
                        e.getMessage() == null ? e.getClass()
                            .getSimpleName() : e.getMessage());
                } catch (ThreadDeath | VirtualMachineError fatal) {
                    throw fatal;
                } catch (Throwable failure) {
                    throw new InvocationTargetException(failure);
                }
            }
        }
        throw new RpcException(found ? "invalid parameter signature" : "unknown method");
    }

    Object[] arguments(RpcContext context, RpcArguments arguments, JsonArray parameters) {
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

}
