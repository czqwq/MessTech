/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.util.Optional;

import com.google.gson.Gson;
import com.google.gson.JsonArray;

import li.cil.oc2.api.bus.device.rpc.RPCInvocation;
import li.cil.oc2.api.bus.device.rpc.RPCMethod;
import li.cil.oc2.api.bus.device.rpc.RPCParameter;

/** State for a single method selection and invocation. No VM or guest data is kept by class-level caches. */
final class Invocation implements RPCInvocation {

    private final RpcContext context;
    private final JsonArray parameters;
    private final RpcArguments arguments;
    private RpcCallbacks selection;
    private Class<?>[] signature;
    private Object[] deserialized;
    private Object[] converted;
    private boolean allowEnergy;

    Invocation(RpcContext context, JsonArray parameters, byte[][] blobs) {
        this.context = context;
        this.parameters = parameters;
        this.arguments = new RpcArguments(blobs);
    }

    @Override
    public JsonArray getParameters() {
        return parameters;
    }

    @Override
    public Gson getGson() {
        return arguments.gson();
    }

    @Override
    public Optional<Object[]> tryDeserializeParameters(RPCParameter... expected) {
        if (expected.length != parameters.size()) return Optional.empty();
        try {
            Class<?>[] types = new Class<?>[expected.length];
            boolean same = signature != null;
            for (int i = 0; i < types.length; i++) {
                types[i] = expected[i].getType();
                same = same && signature[i] == types[i];
            }
            if (same) return Optional.of(deserialized.clone());
            Object[] values = new Object[expected.length];
            for (int i = 0; i < values.length; i++) {
                values[i] = arguments.convert(parameters.get(i), types[i]);
            }
            signature = types;
            deserialized = values;
            return Optional.of(values.clone());
        } catch (IllegalArgumentException | ArithmeticException e) {
            return Optional.empty();
        }
    }

    /** Retain a selected signature's decoded arguments only until the actual method is entered. */
    Object[] bind(RpcCallbacks method) {
        if (selection == method) return converted;
        try {
            Object[] result = method.arguments(context, arguments, parameters);
            if (result != null) {
                selection = method;
                converted = result;
            }
            return result;
        } catch (IllegalArgumentException | ArithmeticException e) {
            return null;
        }
    }

    @Override
    public boolean consumeEnergy(int amount) {
        if (!allowEnergy) throw new IllegalStateException("energy can only be consumed in synchronized calls");
        return context.consumeEnergy(amount);
    }

    Object call(RPCMethod method) throws Throwable {
        allowEnergy = method.isSynchronized();
        try {
            return method.invoke(this);
        } finally {
            allowEnergy = false;
        }
    }
}
