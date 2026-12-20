/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import li.cil.oc2.api.bus.device.Device;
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

    public RpcDevice(String stableKey, String type, Object callbacks, String... aliases) {
        this(UUID.nameUUIDFromBytes(stableKey.getBytes(StandardCharsets.UTF_8)), type, callbacks, aliases);
    }

    public RpcDevice(UUID id, String type, Object callbacks, String... aliases) {
        this(id, type, callbacks, null, null, aliases);
    }

    /** Validate external callback signatures before an add-on can enter a running bus. */
    public static RpcDevice external(UUID id, Device device, BooleanSupplier access, String... aliases) {
        RpcDevice binding = new RpcDevice(id, device.getTypeName(), device.getCallbacks(), device, access, aliases);
        boolean rpc = !RpcCallbacks.of(binding)
            .isEmpty();
        boolean io = MlapiBus.hasCallbacks(binding);
        if (!rpc && !io) throw new IllegalArgumentException("Expected public OC2 callback methods");
        return binding;
    }

    private RpcDevice(UUID id, String type, Object callbacks, Device device, BooleanSupplier access, String[] aliases) {
        this.id = Objects.requireNonNull(id, "id");
        this.type = Objects.requireNonNull(type, "type");
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
        this.aliases = Collections.unmodifiableList(Arrays.asList(aliases.clone()));
        this.contexts = new CopyOnWriteArrayList<>();
        attachment = device == null ? null : new DeviceAttachment(device, callbacks, access);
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
