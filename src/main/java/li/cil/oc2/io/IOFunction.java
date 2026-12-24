/* SPDX-License-Identifier: MIT */

package li.cil.oc2.io;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntPredicate;

import li.cil.oc2.api.bus.device.io.IOInvocation;
import li.cil.oc2.api.bus.device.io.IOMethod;

/**
 * A validated OC2 callback. Cache unbound handles only, so the cache cannot retain a world
 * or a tile entity after its bus disappears.
 */
final class IOFunction {

    private static final ClassValue<Map<Integer, IOFunction>> FUNCTIONS = new ClassValue<>() {

        @Override
        protected Map<Integer, IOFunction> computeValue(Class<?> type) {
            Map<Integer, IOFunction> functions = new HashMap<>();
            for (Method method : type.getMethods()) {
                if (method.isBridge() || method.isSynthetic()) continue;
                IOCallback definition = method.getAnnotation(IOCallback.class);
                li.cil.oc2.api.bus.device.object.IOCallback external = method
                    .getAnnotation(li.cil.oc2.api.bus.device.object.IOCallback.class);
                if (definition == null && external == null) continue;
                int code = definition != null ? definition.value() : external.value();
                if (code < 0 || code > IOCallback.MAX_CODE || functions.containsKey(code)) {
                    throw new IllegalArgumentException("Invalid or duplicate MLAPI code " + code + " for " + method);
                }
                boolean synchronize = definition != null ? definition.synchronize() : external.synchronize();
                int energy = definition != null ? definition.energy() : external.energy();
                functions.put(code, new IOFunction(method, synchronize, energy, external != null));
            }
            return Collections.unmodifiableMap(functions);
        }
    };

    private final MethodHandle handle;
    private final IOMethod custom;
    private final boolean publicApi;
    private final boolean mainThread;
    private final int energy;
    private final boolean input;
    private final boolean output;

    static Map<Integer, IOFunction> of(Object callbacks) {
        return FUNCTIONS.get(callbacks.getClass());
    }

    static boolean hasPublicMethods(Class<?> type) {
        for (IOFunction function : FUNCTIONS.get(type)
            .values()) if (function.publicApi) return true;
        return false;
    }

    static Map<Integer, IOFunction> fromMethods(Iterable<IOMethod> methods) {
        Map<Integer, IOFunction> functions = new HashMap<>();
        for (IOMethod method : methods) {
            int code = method.getCode();
            if (code < 0 || code > IOCallback.MAX_CODE || functions.containsKey(code)) {
                throw new IllegalArgumentException("Invalid or duplicate MLAPI code " + code);
            }
            functions.put(code, new IOFunction(method));
        }
        return Collections.unmodifiableMap(functions);
    }

    IOMethod bind(int code, Object target) {
        return publicApi ? new Bound(code, target, this) : null;
    }

    private record Bound(int code, Object target, IOFunction function) implements IOMethod {

        @Override
        public int getCode() {
            return code;
        }

        @Override
        public boolean isSynchronized() {
            return function.mainThread;
        }

        @Override
        public void invoke(IOInvocation invocation) throws Throwable {
            function.invoke(target, invocation.getInput(), invocation.getOutput(), invocation::consumeEnergy);
        }
    }

    private IOFunction(IOMethod method) {
        this.custom = method;
        this.mainThread = method.isSynchronized();
        this.publicApi = true;
        this.handle = null;
        this.energy = 0;
        this.input = this.output = false;
    }

    private IOFunction(Method method, boolean mainThread, int energy, boolean publicApi) {
        this.publicApi = publicApi;
        this.custom = null;
        this.mainThread = mainThread;
        this.energy = energy;
        if (energy < 0 || (energy > 0 && !mainThread)) {
            throw new IllegalArgumentException("Invalid MLAPI energy cost for " + method);
        }
        Class<?>[] params = method.getParameterTypes();
        input = params.length > 0 && (params[0] == IOInputStream.class || params[0] == InputStream.class
            || params[0] == li.cil.oc2.api.bus.device.io.IOInputStream.class);
        int last = params.length - 1;
        output = last >= 0 && (params[last] == IOOutputStream.class || params[last] == OutputStream.class
            || params[last] == li.cil.oc2.api.bus.device.io.IOOutputStream.class);
        if (Modifier.isStatic(method.getModifiers()) || method.getReturnType() != void.class
            || params.length != (input ? 1 : 0) + (output ? 1 : 0)) {
            throw new IllegalArgumentException("Invalid MLAPI signature for " + method);
        }
        try {
            // Adapters can be private nested classes. Only annotated public methods get here.
            if (!Modifier.isPublic(
                method.getDeclaringClass()
                    .getModifiers()))
                method.setAccessible(true);
            handle = MethodHandles.lookup()
                .unreflect(method);
        } catch (IllegalAccessException e) {
            throw new IllegalArgumentException("Inaccessible MLAPI callback " + method, e);
        }
    }

    boolean mainThread() {
        return mainThread;
    }

    void invoke(Object target, InputStream arguments, OutputStream results, IntPredicate consumeEnergy)
        throws Throwable {
        if (custom != null) {
            custom.invoke(new IOInvocation() {

                @Override
                public InputStream getInput() {
                    return arguments;
                }

                @Override
                public OutputStream getOutput() {
                    return results;
                }

                @Override
                public boolean consumeEnergy(int amount) {
                    if (amount < 0) throw new IllegalArgumentException("negative energy amount");
                    if (!mainThread)
                        throw new IllegalStateException("energy can only be consumed in synchronized calls");
                    return consumeEnergy.test(amount);
                }
            });
            return;
        }
        if (energy > 0 && !consumeEnergy.test(energy)) {
            throw new IllegalStateException("Insufficient energy");
        }
        if (input && output) {
            handle.invoke(target, new IOInputStream(arguments), new IOOutputStream(results));
        } else if (input) {
            handle.invoke(target, new IOInputStream(arguments));
        } else if (output) {
            handle.invoke(target, new IOOutputStream(results));
        } else {
            handle.invoke(target);
        }
    }
}
