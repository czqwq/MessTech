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
                functions.put(code, new IOFunction(method, synchronize, energy));
            }
            return Collections.unmodifiableMap(functions);
        }
    };

    private final MethodHandle handle;
    private final boolean mainThread;
    private final int energy;
    private final boolean input;
    private final boolean output;

    static Map<Integer, IOFunction> of(Object callbacks) {
        return FUNCTIONS.get(callbacks.getClass());
    }

    private IOFunction(Method method, boolean mainThread, int energy) {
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
