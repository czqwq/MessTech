/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import li.cil.oc2.api.bus.device.Device;
import li.cil.oc2.api.bus.device.io.IODevice;
import li.cil.oc2.api.bus.device.object.LifecycleAwareDevice;
import li.cil.oc2.api.bus.device.rpc.RPCDevice;
import li.cil.oc2.io.IOBusContext;
import li.cil.oc2.io.IOEventSource;

/** A provider may contribute to several protocols and survive unrelated topology changes. */
final class DeviceAttachment implements RpcEventSource, IOEventSource {

    private static final Logger LOG = LogManager.getLogger(DeviceAttachment.class);

    final Device device;
    final int slot;
    private final BooleanSupplier present;
    private final BooleanSupplier access;
    private final LifecycleAwareDevice lifecycle;
    private final Set<Object> started = Collections.newSetFromMap(new IdentityHashMap<>());
    private int mounts;
    private boolean failed;
    private boolean retained;
    private boolean retired;

    DeviceAttachment(Device device, Object callbacks, int slot, BooleanSupplier present, BooleanSupplier access) {
        this.device = device;
        this.slot = slot;
        this.present = Objects.requireNonNull(present, "present");
        this.access = Objects.requireNonNull(access, "access");
        lifecycle = callbacks instanceof LifecycleAwareDevice listener ? listener : null;
    }

    boolean isPresent() {
        return !retired && present.getAsBoolean();
    }

    boolean canAccess() {
        return !retired && !failed && access.getAsBoolean();
    }

    void retain() {
        retained = true;
    }

    void release() {
        if (retired) return;
        retired = true;
        retained = false;
        if (mounts == 0) cleanup(device::dispose);
    }

    void mountVM() {
        if (mounts++ == 0) failed = false;
    }

    void unmountVM() {
        if (--mounts == 0) {
            failed = false;
            if (!retained) cleanup(device::dispose);
        }
    }

    @Override
    public void mountRpc(RpcContext context) {
        mount(context, () -> {
            if (device instanceof RPCDevice rpc) rpc.mount(context);
            else if (lifecycle != null) lifecycle.onDeviceMounted(context);
        });
    }

    @Override
    public void unmountRpc(RpcContext context) {
        unmount(context, () -> {
            if (device instanceof RPCDevice rpc) rpc.unmount(context);
            else if (lifecycle != null) lifecycle.onDeviceUnmounted(context);
        });
    }

    @Override
    public void mountIO(IOBusContext context) {
        mount(context, () -> {
            if (device instanceof IODevice io) io.mountIO(context);
            else if (lifecycle != null) lifecycle.onIODeviceMounted(context);
        });
    }

    @Override
    public void unmountIO(IOBusContext context) {
        unmount(context, () -> {
            if (device instanceof IODevice io) io.unmountIO(context);
            else if (lifecycle != null) lifecycle.onIODeviceUnmounted(context);
        });
    }

    private void mount(Object context, Runnable hook) {
        mountVM();
        if (failed || retired) return;
        try {
            if (!access.getAsBoolean()) {
                failed = true;
                return;
            }
            // A partially initialized listener must also get its cleanup callback.
            started.add(context);
            hook.run();
        } catch (RuntimeException | LinkageError error) {
            failed = true;
            LOG.warn(
                "Failed to mount OC2 external device " + device.getClass()
                    .getName(),
                error);
        }
    }

    private void unmount(Object context, Runnable hook) {
        if (started.remove(context)) cleanup(hook);
        unmountVM();
    }

    private void cleanup(Runnable hook) {
        try {
            hook.run();
        } catch (RuntimeException | LinkageError error) {
            LOG.warn(
                "Failed to release OC2 external device " + device.getClass()
                    .getName(),
                error);
        }
    }
}
