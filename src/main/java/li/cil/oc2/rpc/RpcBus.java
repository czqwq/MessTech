/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import li.cil.ceres.api.Serialized;
import li.cil.oc2.MachineHost;
import li.cil.oc2.vm.MountContext;
import li.cil.sedna.api.device.serial.SerialDevice;

/**
 * OC2 high-level device bus. The VM worker pumps port buffers and answers metadata queries from snapshots.
 * MountContext joins the worker before tick, bus changes, saving and disposal, so all world access and
 * permission checks happen on the server.
 */
public final class RpcBus {

    private static final Logger LOGGER = LogManager.getLogger(RpcBus.class);
    private static final String INTERNAL = "internal error";

    private final MachineHost host;
    private final Map<RpcDevice, RpcContext> contexts = new IdentityHashMap<>();
    private final Map<UUID, Group> groups = new TreeMap<>();
    private JsonArray listing = new JsonArray();
    private JsonObject pendingInvocation;
    private int liveLayout;
    private volatile boolean closed;
    private long nextLog;

    @Serialized
    private final RpcChannels channels;
    @Serialized
    private volatile int generation;
    @Serialized
    private int savedLayout;

    RpcBus(MachineHost host, SerialDevice rpc, SerialDevice blob, SerialDevice event) {
        this.host = host;
        channels = new RpcChannels(rpc, blob, event);
    }

    public static RpcBus mount(MountContext context, SerialDevice rpc, SerialDevice blob, SerialDevice event)
        throws IOException {
        context.reserve(RpcCodec.MAX_PAYLOAD);
        RpcBus bus = new RpcBus(context.host(), rpc, blob, event);
        context.state(bus, bus.channels);
        context.onClose(bus::close);
        context.onStep(bus::step);
        context.onTick(bus::tick);
        context.onBusChanged(
            () -> bus.rebuild(
                context.host()
                    .rpcDevices()));
        bus.rebuild(
            context.host()
                .rpcDevices());
        return bus;
    }

    MachineHost host() {
        return host;
    }

    void rebuild(List<RpcDevice> devices) {
        if (closed) return;
        // A provider id names a slot or face. The next physical device there must not receive the
        // previous one's already queued writes, even when both advertise the same methods.
        UUID pendingId = pendingDeviceId();
        Group previous = pendingId == null ? null : groups.get(pendingId);
        // A provider can be reached through multiple interfaces. A stable ordering keeps list/find deterministic.
        Map<Object, UUID> lowest = new IdentityHashMap<>();
        for (RpcDevice device : devices) {
            lowest.merge(device.identity(), device.id(), (a, b) -> a.compareTo(b) < 0 ? a : b);
        }
        groups.clear();
        Set<Object> published = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<RpcDevice> current = Collections.newSetFromMap(new IdentityHashMap<>());
        for (RpcDevice device : devices) {
            UUID id = lowest.get(device.identity());
            Group group = groups.computeIfAbsent(id, ignored -> new Group());
            group.names.add(device.type());
            for (String alias : device.aliases()) {
                if (alias != null && !alias.isEmpty()) group.names.add(alias);
            }
            if (!id.equals(device.id()) || device.methods()
                .isEmpty() || !published.add(device.identity())) {
                continue;
            }
            group.devices.add(device);
            current.add(device);
        }
        groups.values()
            .removeIf(group -> group.devices.isEmpty());
        listing = list();
        liveLayout = listing.hashCode();
        for (Group group : groups.values()) {
            group.description = RpcCallbacks.describe(group.devices);
            liveLayout = 31 * liveLayout + group.description.hashCode();
        }
        savedLayout = liveLayout;
        generation++;
        if (pendingId != null && changedBinding(previous, groups.get(pendingId))) {
            int requestId = pendingInvocation.has("id") ? RpcArguments.integer(pendingInvocation.get("id")) : 0;
            pendingInvocation = null;
            reply("error", requestId, "unknown device");
        }
        Map<DeviceAttachment, RpcDevice> bindings = new IdentityHashMap<>();
        for (RpcDevice device : current) {
            if (device.guarded()) bindings.put(device.attachment(), device);
        }
        Map<RpcDevice, RpcContext> renamed = new IdentityHashMap<>();
        Iterator<Map.Entry<RpcDevice, RpcContext>> iterator = contexts.entrySet()
            .iterator();
        while (iterator.hasNext()) {
            Map.Entry<RpcDevice, RpcContext> entry = iterator.next();
            if (current.contains(entry.getKey())) continue;
            RpcDevice alias = bindings.get(
                entry.getKey()
                    .attachment());
            if (alias == null) unmount(entry.getKey(), entry.getValue());
            else renamed.put(alias, entry.getValue());
            iterator.remove();
        }
        contexts.putAll(renamed);
        for (RpcDevice device : current) {
            if (contexts.containsKey(device)) continue;
            RpcContext context = new RpcContext(device.id(), this);
            contexts.put(device, context);
            device.mount(context);
        }
        sendEvent(null, "devicesChanged", null);
    }

    private UUID pendingDeviceId() {
        if (pendingInvocation == null) return null;
        JsonElement data = pendingInvocation.get("data");
        if (data == null || !data.isJsonObject()) return null;
        try {
            return RpcArguments.uuid(RpcCodec.string(data.getAsJsonObject(), "deviceId"));
        } catch (RuntimeException malformed) {
            // Normal dispatch will report a malformed request.
            return null;
        }
    }

    private static boolean changedBinding(Group previous, Group current) {
        if (previous == null || current == null) return true;
        for (RpcDevice device : previous.devices) {
            if (device.guarded() && current.devices.stream()
                .noneMatch(d -> d.identity() == device.identity())) {
                return true;
            }
        }
        for (RpcDevice device : current.devices) {
            if (device.guarded() && previous.devices.stream()
                .noneMatch(d -> d.identity() == device.identity())) {
                return true;
            }
        }
        return false;
    }

    void close() {
        if (closed) return;
        closed = true;
        contexts.forEach(this::unmount);
        contexts.clear();
        groups.clear();
    }

    private void unmount(RpcDevice device, RpcContext context) {
        try {
            device.unmount(context);
        } catch (RuntimeException e) {
            logFailure(e);
        }
    }

    boolean sendEvent(UUID deviceId, String type, Object data) {
        if (closed || type == null || type.isEmpty()) return false;
        try {
            RpcCodec.Packet packet = RpcCodec.encode(type, 0, generation, deviceId, data, true);
            return !closed && channels.enqueue(packet.frame());
        } catch (RpcException e) {
            if (RpcCodec.TOO_LARGE.equals(e.getMessage())) channels.drop();
            return false;
        } catch (RuntimeException e) {
            logFailure(e);
            return false;
        }
    }

    void step(int cycles) {
        if (channels.poll()) process(false);
        channels.flush(generation);
    }

    void tick() {
        if (closed) return;
        // Loading a snapshot replaces the pre-boot notification queue and generation. A different set of
        // external devices may now be connected, so invalidate the guest's cached device list on resume.
        if (savedLayout != liveLayout) {
            savedLayout = liveLayout;
            generation++;
            sendEvent(null, "devicesChanged", null);
        }
        if (channels.pending) process(true);
    }

    private void process(boolean serverThread) {
        // The entire unprocessed frame is saved while pending. A resumed invocation resolves its device
        // against the live bus, and a detached device can therefore never receive queued work.
        int id = 0;
        try {
            if (channels.requestLength < 0) throw new RpcException(RpcCodec.TOO_LARGE);
            JsonObject request = pendingInvocation != null ? pendingInvocation
                : RpcCodec.parse(channels.request, channels.requestLength);
            pendingInvocation = null;
            if (request.has("id")) id = RpcArguments.integer(request.get("id"));
            String type = RpcCodec.string(request, "type");
            if (!serverThread && "invoke".equals(type)) {
                pendingInvocation = request;
                return;
            }
            byte[][] blobs = RpcCodec.unpack(request, type, channels.payload, channels.payloadLength);
            switch (type) {
                case "list" -> reply("list", id, listing);
                case "methods" -> {
                    Group device = device(RpcCodec.string(request, "data"));
                    reply("methods", id, device.description);
                }
                case "invoke" -> {
                    JsonElement data = request.get("data");
                    if (data == null || !data.isJsonObject()) throw new RpcException("missing invocation data");
                    JsonObject invocation = data.getAsJsonObject();
                    Group device = device(RpcCodec.string(invocation, "deviceId"));
                    String name = RpcCodec.string(invocation, "name");
                    JsonArray parameters = RpcCodec.parameters(invocation);
                    int requestId = id;
                    RpcCallbacks.invoke(
                        device.devices,
                        contexts,
                        name,
                        parameters,
                        blobs,
                        result -> reply("result", requestId, result));
                }
                default -> throw new RpcException("unknown message type");
            }
        } catch (RpcException e) {
            String message = e.getMessage();
            reply("error", id, message.length() <= 4096 ? message : INTERNAL);
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException e) {
            reply("error", id, RpcCodec.MALFORMED);
        } catch (ReflectiveOperationException | RuntimeException e) {
            logFailure(e);
            reply("error", id, INTERNAL);
        }
    }

    private Group device(String id) {
        Group group = groups.get(RpcArguments.uuid(id));
        if (group == null) throw new RpcException("unknown device");
        return group;
    }

    private JsonArray list() {
        JsonArray devices = new JsonArray();
        groups.forEach((id, group) -> {
            JsonObject device = new JsonObject();
            device.addProperty("deviceId", id.toString());
            JsonArray names = new JsonArray();
            for (String name : group.names) {
                names.add(new JsonPrimitive(name));
            }
            device.add("typeNames", names);
            devices.add(device);
        });
        return devices;
    }

    private void reply(String type, int id, Object data) {
        channels.respond(RpcCodec.encode(type, id, generation, null, data, false));
    }

    private synchronized void logFailure(Exception e) {
        long now = System.currentTimeMillis();
        if (now < nextLog) return;
        nextLog = now + 60_000L;
        LOGGER.warn("OC2 peripheral call failed", e);
    }

    private static final class Group {

        final List<RpcDevice> devices = new ArrayList<>();
        final Set<String> names = new TreeSet<>();
        JsonArray description;
    }
}
