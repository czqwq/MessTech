/* SPDX-License-Identifier: MIT */

package li.cil.oc2.vm;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.common.eventbus.EventBus;

import li.cil.ceres.api.Serialized;
import li.cil.oc2.api.bus.device.vm.FirmwareLoader;
import li.cil.oc2.api.bus.device.vm.VMDevice;
import li.cil.oc2.api.bus.device.vm.VMDeviceLoadResult;
import li.cil.oc2.api.bus.device.vm.event.VMInitializationException;
import li.cil.oc2.api.bus.device.vm.event.VMInitializingEvent;
import li.cil.oc2.api.bus.device.vm.event.VMPausingEvent;
import li.cil.oc2.api.bus.device.vm.event.VMResumedRunningEvent;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.sedna.device.flash.FlashMemoryDevice;
import li.cil.sedna.memory.SimpleMemoryMap;
import li.cil.sedna.riscv.R5Board;

/** One guest's ordered set of third-party MMIO or port devices. No provider or world access on the CPU worker. */
final class VMDevices {

    private static final Logger LOG = LogManager.getLogger(VMDevices.class);
    // A tile may be exposed by different controllers or multiple faces. It must not be mounted on two CPUs.
    private static final Set<VMDevice> ACTIVE = Collections.newSetFromMap(new IdentityHashMap<>());
    private final MountContext context;
    private final List<RpcDevice> mounted = new ArrayList<>();
    private EventBus events;
    private VMInitializationException initializationError;
    private boolean firmwareLoader;
    private boolean resumed;
    @Serialized
    private boolean initializing = true;

    VMDevices(MountContext context) {
        this.context = context;
    }

    private static List<RpcDevice> collect(List<RpcDevice> bindings) {
        TreeMap<UUID, RpcDevice> devices = new TreeMap<>();
        for (RpcDevice binding : bindings) {
            if (!(binding.externalDevice() instanceof VMDevice device)) continue;
            RpcDevice old = devices.put(binding.id(), binding);
            if (old != null && old.externalDevice() != device) {
                throw new IllegalArgumentException("Duplicate VM device ID: " + binding.id());
            }
        }
        if (devices.isEmpty()) return Collections.emptyList();
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        List<RpcDevice> unique = new ArrayList<>();
        for (RpcDevice binding : devices.values()) if (seen.add(binding.externalDevice())) unique.add(binding);
        return unique;
    }

    void mount(List<RpcDevice> bindings) throws IOException {
        List<RpcDevice> devices = collect(bindings);
        if (devices.isEmpty()) return;
        context.state(this);
        for (RpcDevice binding : devices) {
            VMDevice device = (VMDevice) binding.externalDevice();
            if (!binding.canAccess()) throw new MountContext.Failure("vm_device_failed");
            VMDeviceContext scope = new VMDeviceContext(context, binding.externalSlot());
            context.identity(
                "vm/" + binding.id()
                    + "/"
                    + binding.externalSlot()
                    + "/"
                    + device.getClass()
                        .getName());
            if (!ACTIVE.add(device)) throw new MountContext.Retry("vm_device_retry");
            try {
                binding.mountVM();
            } catch (RuntimeException | Error failure) {
                ACTIVE.remove(device);
                scope.close();
                throw failure;
            }
            context.onClose(() -> {
                try {
                    if (mounted.remove(binding)) device.unmount();
                } finally {
                    try {
                        scope.close();
                    } finally {
                        ACTIVE.remove(device);
                        binding.unmountVM();
                    }
                }
            });
            VMDeviceLoadResult result;
            try {
                result = device.mount(scope);
            } finally {
                scope.freeze();
            }
            // unmount() pairs only with a successful mount. A failed mount still gives up all claims.
            if (!result.wasSuccessful()) {
                if (!result.isPermanent())
                    throw new MountContext.Retry(code(result.getErrorMessage(), "vm_device_retry"));
                throw new MountContext.Failure(code(result.getErrorMessage(), "vm_device_failed"));
            }
            mounted.add(binding);
            if (device instanceof FirmwareLoader) firmwareLoader = true;
        }
    }

    static String code(IChatComponent message, String fallback) {
        // The 1.7.10 status packet carries a short translation key, never a serialized chat component.
        if (message instanceof ChatComponentTranslation translation) {
            String key = translation.getKey();
            String prefix = "gui.oc2.computer.error.";
            if (key != null && key.startsWith(prefix) && key.length() < 96) return key.substring(prefix.length());
        }
        if (message != null) LOG.warn("VM device error: {}", message);
        return fallback;
    }

    boolean unchanged(List<RpcDevice> bindings) {
        List<RpcDevice> current = collect(bindings);
        if (mounted.size() != current.size()) return false;
        for (int i = 0; i < mounted.size(); i++) {
            RpcDevice before = mounted.get(i);
            RpcDevice now = current.get(i);
            if (before.externalDevice() != now.externalDevice() || before.externalSlot() != now.externalSlot()
                || !before.id()
                    .equals(now.id())
                || !now.canAccess()) return false;
        }
        return true;
    }

    boolean present() {
        for (int i = 0; i < mounted.size(); i++) {
            if (!mounted.get(i)
                .isPresent()) return false;
        }
        return true;
    }

    boolean hasDevices() {
        return !mounted.isEmpty();
    }

    boolean hasFirmwareLoader() {
        return firmwareLoader;
    }

    void register(Object subscriber) {
        if (events == null) {
            events = new EventBus((error, subscriberContext) -> {
                if (error instanceof VMInitializationException failed) initializationError = failed;
                else {
                    LOG.error("VM device lifecycle event failed", error);
                    initializationError = new VMInitializationException();
                }
            });
        }
        events.register(subscriber);
    }

    private void post(Object event) {
        if (events == null) return;
        initializationError = null;
        events.post(event);
        if (initializationError != null) throw initializationError;
    }

    void resume(byte[] bootRom) {
        if (events == null || resumed) return;
        if (initializing) {
            if (context.board() instanceof R5Board r5) {
                try (VMDeviceContext.GuestMemory memory = new VMDeviceContext.GuestMemory(context.memory())) {
                    post(new VMInitializingEvent(memory, r5.getDefaultProgramStart()));
                }
            } else {
                // The Z80 runs from ROM. Writes through its normal bus would silently go to shadow RAM instead.
                SimpleMemoryMap rom = new SimpleMemoryMap();
                rom.addDevice(
                    0,
                    new FlashMemoryDevice(
                        ByteBuffer.wrap(bootRom)
                            .order(ByteOrder.LITTLE_ENDIAN),
                        false));
                try (VMDeviceContext.GuestMemory memory = new VMDeviceContext.GuestMemory(rom)) {
                    post(new VMInitializingEvent(memory, 0));
                }
            }
            initializing = false;
        }
        post(new VMResumedRunningEvent());
        resumed = true;
    }

    void pause() {
        if (!resumed) return;
        resumed = false;
        post(new VMPausingEvent());
    }
}
