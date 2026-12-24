/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import net.minecraft.nbt.NBTTagCompound;

import li.cil.oc.api.machine.Arguments;
import li.cil.oc.api.machine.Callback;
import li.cil.oc.api.machine.Machine;
import li.cil.oc.api.network.Component;
import li.cil.oc.api.network.ManagedEnvironment;
import li.cil.oc.api.network.Node;
import li.cil.oc.server.driver.CompoundBlockEnvironment;
import li.cil.oc.server.driver.Registry;
import li.cil.oc.server.machine.ArgumentsImpl;
import li.cil.oc.server.machine.Callbacks;
import li.cil.oc2.Config;
import li.cil.oc2.integration.computronics.ComputronicsCalls;
import li.cil.oc2.rpc.RpcCallbacks;
import li.cil.oc2.rpc.RpcMethod;
import scala.Tuple2;
import scala.collection.JavaConverters;
import scala.collection.mutable.WrappedArray;

/** Native OC component discovery, callback dispatch and scoped userdata operations for the OC2 guest. */
public abstract class GuestCalls implements RpcCallbacks.ReplyOwner {

    static final Object[] EMPTY = new Object[0];
    final NativeBridge bridge;
    final ValueTable values;
    private Map<String, String> known = Collections.emptyMap();

    GuestCalls(NativeBridge bridge) {
        this.bridge = bridge;
        values = new ValueTable(bridge, this::visible);
    }

    @Override
    public RpcCallbacks.PendingReply beginReply() {
        return values.beginReply();
    }

    void reset() {
        known = Collections.emptyMap();
        values.clear();
    }

    void saveKnown(NBTTagCompound tag) {
        GuestSnapshot.saveKnown(tag, known);
    }

    void restoreKnown(NBTTagCompound tag) {
        known = GuestSnapshot.restoreKnown(tag);
    }

    void disconnected(Component component) {
        values.disconnected(component);
    }

    void refresh() {
        Map<String, String> current = list();
        for (Map.Entry<String, String> previous : known.entrySet()) {
            if (!previous.getValue()
                .equals(current.get(previous.getKey()))) {
                bridge.signal("component_removed", previous.getKey(), previous.getValue());
            }
        }
        for (Map.Entry<String, String> entry : current.entrySet()) {
            if (!entry.getValue()
                .equals(known.get(entry.getKey()))) {
                bridge.signal("component_added", entry.getKey(), entry.getValue());
            }
        }
        known = current;
    }

    boolean visible(Component component) {
        if (!Config.allowOCComponents || !bridge.connected()
            || component == bridge.node
            || component.network() != bridge.node.network()
            || component.address() == null
            || !component.canBeReachedFrom(bridge.node)
            || !component.canBeSeenFrom(bridge.node)
            || !bridge.drivers.valid(component)
            || !allowed(component)) return false;
        return !(component.host() instanceof Machine machine) || bridge.canAccess(machine);
    }

    static boolean allowed(Component component) {
        if (!allowedName(component.name())) return false;
        // An OC Adapter can combine several drivers. Its public name belongs to the highest-priority one,
        // but the resulting component exposes callbacks of all of them.
        if (component.host() instanceof CompoundBlockEnvironment compound) {
            scala.collection.Iterator<Tuple2<String, ManagedEnvironment>> children = compound.environments()
                .iterator();
            while (children.hasNext()) {
                if (children.next()
                    ._2()
                    .node() instanceof Component child && !allowedName(child.name())) return false;
            }
        }
        return true;
    }

    private static boolean allowedName(String name) {
        return name != null && !name.isEmpty()
            && !"debug".equals(name)
            && !"internet".equals(name)
            && !"command_block".equals(name);
    }

    Component get(String address) {
        if (bridge.connected() && address != null && !address.isEmpty() && address.length() <= 128) {
            Node candidate = bridge.node.network()
                .node(address);
            if (candidate instanceof Component component && visible(component)) return component;
        }
        throw new IllegalArgumentException("No such OC component");
    }

    @RpcMethod
    public Map<String, String> list() {
        return list(null);
    }

    @RpcMethod(parameters = "type")
    public Map<String, String> list(String type) {
        Map<String, String> result = new TreeMap<>();
        if (Config.allowOCComponents && bridge.connected()) {
            for (Node node : bridge.node.reachableNodes()) {
                if (node instanceof Component component && (type == null || type.equals(component.name()))
                    && visible(component)) result.put(component.address(), component.name());
            }
        }
        return result;
    }

    @RpcMethod(parameters = "address")
    public int slot(String address) {
        return bridge.slot(get(address).address());
    }

    @RpcMethod(parameters = "address")
    public int databaseWaitTicks(String address) {
        return bridge.databaseWaitTicks(address);
    }

    @RpcMethod(parameters = "address")
    public Map<String, Boolean> methods(String address) {
        Component component = get(address);
        Map<String, Boolean> result = new TreeMap<>();
        for (String name : component.methods()) result.put(
            name,
            component.annotation(name)
                .direct());
        return result;
    }

    private static void addField(Map<String, Map<String, Boolean>> fields, String name, Callback annotation) {
        if (!annotation.getter() && !annotation.setter()) return;
        Map<String, Boolean> field = new LinkedHashMap<>();
        field.put("getter", annotation.getter());
        field.put("setter", annotation.setter());
        field.put("direct", annotation.direct());
        fields.put(name, field);
    }

    @RpcMethod(parameters = "address")
    public Map<String, Map<String, Boolean>> fields(String address) {
        Component component = get(address);
        Map<String, Map<String, Boolean>> result = new TreeMap<>();
        for (String name : component.methods()) addField(result, name, component.annotation(name));
        return result;
    }

    @RpcMethod(parameters = { "address", "method" })
    public String doc(String address, String method) {
        return annotation(get(address), method).doc();
    }

    private static Callback annotation(Component component, String method) {
        if (method == null || !component.methods()
            .contains(method)) throw new IllegalArgumentException("Unknown OC method");
        return component.annotation(method);
    }

    @RpcMethod(parameters = { "address", "method" })
    public Object[] call(String address, String method) {
        return call(address, method, EMPTY);
    }

    @RpcMethod(parameters = { "address", "method", "args" })
    public Object[] call(String address, String method, Object[] args) {
        Component component = get(address);
        Callback callback = annotation(component, method);
        Object[] nativeArgs = OCValues.arguments(values, args);
        ComputronicsCalls.prepare(component.name(), method, nativeArgs);
        return bridge.invoke(component, callback, () -> {
            Object[] result = bridge.drivers
                .withPower(component, method, nativeArgs, () -> component.invoke(method, bridge, nativeArgs));
            return fileCapacity(component.name(), method, result);
        });
    }

    /** OC maps unbounded storage to positive infinity. Keep JSON finite and restore it in the OC1 Lua adapter. */
    static Object[] fileCapacity(String component, String method, Object[] result) {
        if ("filesystem".equals(component) && "spaceTotal".equals(method)
            && result != null
            && result.length == 1
            && result[0] instanceof Double value
            && value == Double.POSITIVE_INFINITY) {
            return new Object[] { -1 };
        }
        return result;
    }

    @RpcMethod(parameters = { "address", "method" })
    public Object[] invoke(String address, String method) {
        return call(address, method);
    }

    @RpcMethod(parameters = { "address", "method", "args" })
    public Object[] invoke(String address, String method, Object[] args) {
        return call(address, method, args);
    }

    @RpcMethod(parameters = { "operation", "target", "method" })
    public Map<String, Object> tryInvoke(String operation, String target, String method) {
        return tryInvoke(operation, target, method, EMPTY);
    }

    /**
     * Single-call protocol for OC1 Lua. The outer envelope cannot be confused with callback data, including
     * nil, a table containing waitTicks, or an exception after a side effect. A batch may have already run a
     * prefix of its operations and deliberately has no retryable form.
     */
    @RpcMethod(parameters = { "operation", "target", "method", "args" })
    public Map<String, Object> tryInvoke(String operation, String target, String method, Object[] args) {
        if (operation == null || target == null || method == null || args == null) {
            throw new IllegalArgumentException("Invalid OC invocation");
        }
        try {
            Object result = switch (operation) {
                case "call" -> call(target, method, args);
                case "valueCall" -> valueCall(target, method, args);
                case "valueInvoke" -> valueInvoke(target, args);
                case "valueApply" -> {
                    if (args.length != 1) throw new IllegalArgumentException("Expected OC key");
                    yield valueApply(target, args[0]);
                }
                case "valueUnapply" -> {
                    if (args.length != 2) throw new IllegalArgumentException("Expected OC key and value");
                    valueUnapply(target, args[0], args[1]);
                    yield null;
                }
                default -> throw new IllegalArgumentException("Unknown OC operation");
            };
            return Collections.singletonMap("result", result);
        } catch (NativeBridge.Paused paused) {
            return Collections.singletonMap("waitTicks", paused.ticks);
        }
    }

    @RpcMethod(parameters = { "address", "calls" })
    public List<Object[]> batch(String address, List<Map<String, Object>> calls) {
        if (calls == null || calls.size() > 64) throw new IllegalArgumentException("Invalid OC batch");
        List<Object[]> results = new ArrayList<>();
        try (ValueTable.Reply reply = values.beginReply()) {
            for (Map<String, Object> entry : calls) {
                if (entry == null || !(entry.get("method") instanceof String method)) {
                    throw new IllegalArgumentException("Invalid OC batch method");
                }
                Object data = entry.get("args");
                if (data == null || data instanceof Map<?, ?>map && map.isEmpty()) results.add(call(address, method));
                else if (data instanceof List<?>list) results.add(call(address, method, list.toArray()));
                else throw new IllegalArgumentException("Invalid OC batch arguments");
            }
            reply.commit();
            return results;
        }
    }

    // Use OC's callback analyzer, argument checks and converters for userdata, exactly as for native Lua calls.
    private static Map<String, Callbacks.Callback> callbacks(ValueTable.Entry entry) {
        return JavaConverters.mapAsJavaMapConverter(Callbacks.apply(entry.value()))
            .asJava();
    }

    private static Callbacks.Callback callback(ValueTable.Entry entry, String method) {
        Callbacks.Callback callback = callbacks(entry).get(method);
        if (callback == null) throw new IllegalArgumentException("Unknown OC value method");
        return callback;
    }

    private Arguments arguments(Object[] args) {
        return new ArgumentsImpl(WrappedArray.make(OCValues.arguments(values, args)));
    }

    @RpcMethod(parameters = "token")
    public Map<String, Boolean> valueMethods(String token) {
        Map<String, Boolean> result = new TreeMap<>();
        callbacks(values.get(token)).forEach(
            (name, callback) -> result.put(
                name,
                callback.annotation()
                    .direct()));
        return result;
    }

    @RpcMethod(parameters = "token")
    public Map<String, Map<String, Boolean>> valueFields(String token) {
        Map<String, Map<String, Boolean>> result = new TreeMap<>();
        callbacks(values.get(token)).forEach((name, callback) -> addField(result, name, callback.annotation()));
        return result;
    }

    @RpcMethod(parameters = { "token", "method" })
    public String valueDoc(String token, String method) {
        return callback(values.get(token), method).annotation()
            .doc();
    }

    @RpcMethod(parameters = { "token", "method" })
    public Object[] valueCall(String token, String method) {
        return valueCall(token, method, EMPTY);
    }

    @RpcMethod(parameters = { "token", "method", "args" })
    public Object[] valueCall(String token, String method, Object[] args) {
        ValueTable.Entry entry = values.get(token);
        Callbacks.Callback callback = callback(entry, method);
        Arguments arguments = arguments(args);
        return bridge.invoke(
            entry.owner(),
            callback.annotation(),
            () -> Registry.convert(callback.apply(entry.value(), bridge, arguments)));
    }

    @RpcMethod(parameters = "token")
    public Object[] valueInvoke(String token) {
        return valueInvoke(token, EMPTY);
    }

    @RpcMethod(parameters = { "token", "args" })
    public Object[] valueInvoke(String token, Object[] args) {
        ValueTable.Entry entry = values.get(token);
        Arguments arguments = arguments(args);
        return bridge.invoke(
            entry.owner(),
            null,
            () -> Registry.convert(
                entry.value()
                    .call(bridge, arguments)));
    }

    @RpcMethod(parameters = { "token", "key" })
    public Object valueApply(String token, Object key) {
        ValueTable.Entry entry = values.get(token);
        Arguments arguments = arguments(new Object[] { key });
        return bridge.invoke(
            entry.owner(),
            null,
            () -> Registry.convert(
                new Object[] { entry.value()
                    .apply(bridge, arguments) }))[0];
    }

    @RpcMethod(parameters = { "token", "key", "value" })
    public void valueUnapply(String token, Object key, Object value) {
        ValueTable.Entry entry = values.get(token);
        Arguments arguments = arguments(new Object[] { key, value });
        bridge.invoke(entry.owner(), null, () -> {
            entry.value()
                .unapply(bridge, arguments);
            return EMPTY;
        });
    }

    @RpcMethod(parameters = "token")
    public boolean valueDispose(String token) {
        return values.dispose(token);
    }

    @RpcMethod(parameters = "tokens")
    public int valueDisposeMany(String[] tokens) {
        if (tokens == null || tokens.length > ValueTable.LIMIT) throw new IllegalArgumentException("Invalid OC values");
        int removed = 0;
        for (String token : tokens) if (values.dispose(token)) removed++;
        return removed;
    }
}
