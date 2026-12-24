/* SPDX-License-Identifier: MIT */

package li.cil.oc2.io;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import li.cil.oc2.api.bus.device.io.IODevice;
import li.cil.oc2.api.bus.device.object.IOCallbacks;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.sedna.api.device.bus.DeviceDescription;

/**
 * Presents the host's RPC callback objects to Sedna under their short MLAPI names. The device index
 * can change on each scan. Selected devices, pending calls and queued events use a stable key instead.
 */
final class IODeviceRegistry {

    @FunctionalInterface
    interface EventSink {

        boolean sendEvent(UUID key, int code, int value);
    }

    record Binding(RpcDevice device, String name, Map<Integer, IOFunction> methods, List<String> names) {

        UUID id() {
            return device.id();
        }

        Object target() {
            return device.callbacks();
        }

        UUID key() {
            return UUID.nameUUIDFromBytes((id() + "/" + name).getBytes(StandardCharsets.UTF_8));
        }
    }

    private static final Logger LOG = LogManager.getLogger(IODeviceRegistry.class);
    private static final int MAX_DEVICES = 254;
    private static final Comparator<Binding> ORDER = Comparator.comparing(
        (Binding device) -> device.device()
            .guarded() || !"SYSTEM".equals(device.name()))
        .thenComparing(Binding::id)
        .thenComparing(Binding::name)
        .thenComparing(
            device -> device.target()
                .getClass()
                .getName());

    private final EventSink events;
    private final Map<UUID, MountedContext> mounted = new HashMap<>();
    private List<UUID> keys = Collections.emptyList();
    private List<DeviceDescription> descriptions = Collections.emptyList();
    private Map<UUID, Binding> bindings = Collections.emptyMap();
    private volatile Map<UUID, Integer> indices = Collections.emptyMap();

    IODeviceRegistry(EventSink events) {
        this.events = events;
    }

    List<DeviceDescription> descriptions() {
        return descriptions;
    }

    Binding byKey(UUID key) {
        return key == null ? null : bindings.get(key);
    }

    UUID keyAt(int index) {
        return index >= 0 && index < keys.size() ? keys.get(index) : null;
    }

    boolean contains(UUID key) {
        return indices.containsKey(key);
    }

    int indexOf(UUID key) {
        return indices.getOrDefault(key, 0xFF);
    }

    /** Called with the VM worker stopped. Event senders may still be on other threads. */
    void rebuild(List<RpcDevice> devices, IOEventQueue queue) {
        // A single peripheral can be reached via several interfaces. Merge aliases for its whole group,
        // and choose the lowest id so traversal order cannot change the identity.
        Map<Object, RpcDevice> primary = new IdentityHashMap<>();
        List<Object> targets = new ArrayList<>();
        Map<UUID, Set<String>> aliases = new HashMap<>();
        for (RpcDevice device : devices) {
            RpcDevice previous = primary.get(device.identity());
            if (previous == null) targets.add(device.identity());
            if (previous == null || device.id()
                .compareTo(previous.id()) < 0) {
                primary.put(device.identity(), device);
            }
            Set<String> names = aliases.computeIfAbsent(device.id(), unused -> new TreeSet<>());
            for (String alias : device.aliases()) {
                if (alias != null && DeviceDescription.isValidName(alias)) names.add(alias);
            }
        }
        Map<Object, Set<String>> allAliases = new IdentityHashMap<>();
        for (RpcDevice device : devices) {
            allAliases.computeIfAbsent(device.identity(), unused -> new TreeSet<>())
                .addAll(aliases.get(device.id()));
        }

        List<Binding> ordered = new ArrayList<>();
        for (Object target : targets) {
            RpcDevice device = primary.get(target);
            try {
                Map<Integer, IOFunction> methods = device.ioMethods().functions;
                if (methods.isEmpty()) continue;
                String name = device.ioMethods().name;
                List<String> names = new ArrayList<>();
                names.add(name);
                names.addAll(allAliases.get(target));
                ordered.add(new Binding(device, name, methods, names));
            } catch (IllegalArgumentException ex) {
                LOG.warn(
                    "Skipping invalid OC2 MLAPI callback class " + device.callbacks()
                        .getClass()
                        .getName(),
                    ex);
            }
        }
        ordered.sort(ORDER);
        Map<UUID, Binding> next = new LinkedHashMap<>();
        Map<UUID, Integer> positions = new HashMap<>();
        List<DeviceDescription> entries = new ArrayList<>();
        for (Binding binding : ordered) {
            if (next.size() == MAX_DEVICES) break;
            UUID key = binding.key();
            if (next.putIfAbsent(key, binding) != null) continue;
            int index = entries.size();
            positions.put(key, index);
            entries.add(
                new DeviceDescription(
                    IODeviceBusAdapter.DEVICE_CLASS,
                    binding.names(),
                    binding.id()
                        .toString(),
                    index));
        }
        Set<UUID> replaced = new HashSet<>();
        bindings.forEach((key, old) -> {
            Binding now = next.get(key);
            if (now != null && (old.device()
                .guarded()
                || now.device()
                    .guarded())
                && old.device()
                    .identity()
                    != now.device()
                        .identity())
                replaced.add(key);
        });
        bindings = next;
        keys = new ArrayList<>(next.keySet());
        descriptions = Collections.unmodifiableList(entries);
        indices = positions;
        updateContexts(queue, replaced);
    }

    void close() {
        for (MountedContext context : mounted.values()) context.detach();
        mounted.clear();
        indices = Collections.emptyMap();
        descriptions = Collections.emptyList();
        keys = Collections.emptyList();
        bindings = Collections.emptyMap();
    }

    static String nameOf(RpcDevice device) {
        IODeviceDescription definition = device.callbacks()
            .getClass()
            .getAnnotation(IODeviceDescription.class);
        String name;
        if (device.externalDevice() instanceof IODevice external) {
            name = external.getIOName();
        } else if (definition != null) {
            name = definition.name()
                .isEmpty() ? definition.value() : definition.name();
        } else {
            name = device.guarded() || IOCallbacks.hasMethods(device.callbacks())
                ? IOCallbacks.getName(device.callbacks())
                : device.type()
                    .toUpperCase(Locale.ROOT);
        }
        if (name.length() > IODeviceDescription.MAX_NAME_LENGTH || !DeviceDescription.isValidName(name)) {
            throw new IllegalArgumentException("Invalid short device name " + name);
        }
        return name;
    }

    private void updateContexts(IOEventQueue queue, Set<UUID> replaced) {
        Iterator<MountedContext> previous = mounted.values()
            .iterator();
        while (previous.hasNext()) {
            MountedContext context = previous.next();
            Binding binding = bindings.get(context.key);
            if (binding == null || binding.device()
                .ioEvents() != context.source) {
                previous.remove();
                context.detach();
            }
        }
        // Old event sources are detached. Drop their unread records before a new mount can enqueue.
        queue.dropEventsOfDroppedDevices(replaced);
        bindings.forEach((key, binding) -> {
            IOEventSource source = binding.device()
                .ioEvents();
            if (source != null && !mounted.containsKey(key)) {
                MountedContext context = new MountedContext(source, key, events);
                mounted.put(key, context);
                try {
                    source.mountIO(context);
                } catch (RuntimeException ex) {
                    mounted.remove(key);
                    context.detach();
                    LOG.warn("OC2 MLAPI event source failed to mount", ex);
                }
            }
        });
    }

    private static final class MountedContext implements IOBusContext {

        private final IOEventSource source;
        private final UUID key;
        private EventSink events;

        MountedContext(IOEventSource source, UUID key, EventSink events) {
            this.source = source;
            this.key = key;
            this.events = events;
        }

        void detach() {
            synchronized (this) {
                events = null;
            }
            try {
                source.unmountIO(this);
            } catch (RuntimeException ex) {
                LOG.warn("OC2 MLAPI event source failed to unmount", ex);
            }
        }

        @Override
        public synchronized boolean sendEvent(int code, int value) {
            if (code < 0 || code > MAX_EVENT_CODE || value < 0 || value > MAX_EVENT_VALUE) {
                throw new IllegalArgumentException("MLAPI event requires an unsigned byte and an unsigned word");
            }
            return events != null && events.sendEvent(key, code, value);
        }
    }
}
