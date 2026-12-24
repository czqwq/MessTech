/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.RegistryNamespaced;

import com.google.gson.JsonArray;

import li.cil.oc2.api.bus.device.Device;
import li.cil.oc2.api.bus.device.rpc.RPCDevice;
import li.cil.oc2.api.bus.device.rpc.RPCMethodGroup;
import li.cil.oc2.api.bus.device.vm.VMDevice;
import li.cil.oc2.io.IOEventSource;
import li.cil.oc2.io.MlapiBus;

/**
 * A device may expose high-level RPC callbacks and mid-level I/O callbacks on the same object.
 * Multiple capabilities registered with the same stable id appear as one device in the high-level API.
 */
public final class RpcDevice {

    private final UUID id;
    private final String type;
    private final Object callbacks;
    private final List<String> aliases;
    private final List<RpcContext> contexts;
    private final DeviceAttachment attachment;
    private final Map<String, List<RPCMethodGroup>> methods;
    private final JsonArray methodInfo;
    private final MlapiBus.Methods ioMethods;

    public RpcDevice(String stableKey, String type, Object callbacks, String... aliases) {
        this(UUID.nameUUIDFromBytes(stableKey.getBytes(StandardCharsets.UTF_8)), type, callbacks, aliases);
    }

    public RpcDevice(UUID id, String type, Object callbacks, String... aliases) {
        this(id, type, callbacks, null, aliases);
    }

    /** The item's registry name is a secondary name for every capability on both guest buses. */
    public static RpcDevice forItem(String stableKey, String type, Object callbacks, ItemStack stack) {
        return new RpcDevice(stableKey, type, callbacks, itemAliases(stack, Item.itemRegistry));
    }

    static String[] itemAliases(ItemStack stack, RegistryNamespaced registry) {
        String name = stack == null ? null : registry.getNameForObject(stack.getItem());
        return name == null || name.isEmpty() ? new String[0] : new String[] { name };
    }

    /** Validate external callback signatures before an add-on can enter a running bus. */
    public static RpcDevice external(UUID id, Device device, BooleanSupplier access, String... aliases) {
        return external(id, device, -1, access, access, aliases);
    }

    public static RpcDevice external(UUID id, Device device, int slot, BooleanSupplier present, BooleanSupplier access,
        String... aliases) {
        Object target = Objects.requireNonNull(device.getCallbacks(), "callbacks");
        DeviceAttachment attachment = new DeviceAttachment(device, target, slot, present, access);
        RpcDevice binding = new RpcDevice(id, device.getTypeName(), target, attachment, aliases);
        if (binding.methods.isEmpty() && binding.ioMethods.isEmpty() && !(device instanceof VMDevice)) {
            throw new IllegalArgumentException("Expected an OC2 VM device or public callback methods");
        }
        return binding;
    }

    private RpcDevice(UUID id, String type, Object callbacks, DeviceAttachment attachment, String[] aliases) {
        this.id = Objects.requireNonNull(id, "id");
        this.type = Objects.requireNonNull(type, "type");
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
        this.aliases = Collections.unmodifiableList(Arrays.asList(aliases.clone()));
        this.contexts = new CopyOnWriteArrayList<>();
        this.attachment = attachment;
        methodInfo = new JsonArray();
        methods = RpcCallbacks.snapshot(
            externalDevice() instanceof RPCDevice rpc ? rpc.getMethodGroups() : RpcCallbacks.collect(callbacks, false),
            methodInfo);
        ioMethods = new MlapiBus.Methods(this);
    }

    private RpcDevice(RpcDevice device, String alias) {
        id = device.id;
        type = device.type;
        callbacks = device.callbacks;
        String[] names = device.aliases.toArray(new String[device.aliases.size() + 1]);
        names[names.length - 1] = alias;
        aliases = Collections.unmodifiableList(Arrays.asList(names));
        contexts = device.contexts;
        attachment = device.attachment;
        methods = device.methods;
        methodInfo = device.methodInfo;
        ioMethods = device.ioMethods;
    }

    /** A bus-local alias must not outlive its interface or disconnect events sent on the original device. */
    public RpcDevice withAlias(String alias) {
        if (alias == null || alias.isEmpty() || type.equals(alias) || aliases.contains(alias)) return this;
        return new RpcDevice(this, alias);
    }

    public UUID id() {
        return id;
    }

    public String type() {
        return type;
    }

    public Object callbacks() {
        return callbacks;
    }

    Map<String, List<RPCMethodGroup>> methods() {
        return methods;
    }

    JsonArray methodInfo() {
        return methodInfo;
    }

    public MlapiBus.Methods ioMethods() {
        return ioMethods;
    }

    public Device externalDevice() {
        return attachment == null ? null : attachment.device;
    }

    public int externalSlot() {
        return attachment == null ? -1 : attachment.slot;
    }

    public boolean isPresent() {
        return attachment == null || attachment.isPresent();
    }

    /** Called around a VMDevice mount by the host. A combined device may still serve either bus. */
    public void mountVM() {
        attachment.mountVM();
    }

    public void unmountVM() {
        attachment.unmountVM();
    }

    DeviceAttachment attachment() {
        return attachment;
    }

    /** External bindings have face-specific access checks even if two providers return the same tile. */
    public Object identity() {
        return attachment == null ? callbacks : attachment;
    }

    public boolean guarded() {
        return attachment != null;
    }

    public boolean canAccess() {
        return attachment == null || attachment.canAccess();
    }

    public IOEventSource ioEvents() {
        if (attachment != null) return attachment;
        return callbacks instanceof IOEventSource source ? source : null;
    }

    public List<String> aliases() {
        return aliases;
    }

    public boolean sendEvent(String type, Object data) {
        boolean delivered = false;
        for (RpcContext context : contexts) {
            delivered |= context.sendEvent(type, data);
        }
        return delivered;
    }

    void mount(RpcContext context) {
        contexts.add(context);
        if (attachment != null) {
            attachment.mountRpc(context);
        } else if (callbacks instanceof RpcEventSource source) {
            source.mountRpc(context);
        }
    }

    void unmount(RpcContext context) {
        context.detach();
        contexts.remove(context);
        if (attachment != null) {
            attachment.unmountRpc(context);
        } else if (callbacks instanceof RpcEventSource source) {
            source.unmountRpc(context);
        }
    }
}
