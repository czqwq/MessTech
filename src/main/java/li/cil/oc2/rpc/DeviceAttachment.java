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
import li.cil.oc2.api.bus.device.object.LifecycleAwareDevice;
import li.cil.oc2.io.IOBusContext;
import li.cil.oc2.io.IOEventSource;

/** Both protocols may mount the same provider result. Release it once, after both have detached. */
final class DeviceAttachment implements RpcEventSource, IOEventSource {

    private static final Logger LOG = LogManager.getLogger(DeviceAttachment.class);

    private final Device device;
    private final BooleanSupplier access;
    private final LifecycleAwareDevice lifecycle;
    private final Set<Object> started = Collections.newSetFromMap(new IdentityHashMap<>());
    private int mounts;
    private boolean failed;

    DeviceAttachment(Device device, Object callbacks, BooleanSupplier access) {
        this.device = device;
        this.access = Objects.requireNonNull(access, "access");
        lifecycle = callbacks instanceof LifecycleAwareDevice listener ? listener : null;
    }

    boolean canAccess() {
        return mounts > 0 && !failed && access.getAsBoolean();
    }

    @Override
    public void mountRpc(RpcContext context) {
        mount(context, () -> lifecycle.onDeviceMounted(context));
    }

    @Override
    public void unmountRpc(RpcContext context) {
        unmount(context, () -> lifecycle.onDeviceUnmounted(context));
    }

    @Override
    public void mountIO(IOBusContext context) {
        mount(context, () -> lifecycle.onIODeviceMounted(context));
    }

    @Override
    public void unmountIO(IOBusContext context) {
        unmount(context, () -> lifecycle.onIODeviceUnmounted(context));
    }

    private void mount(Object context, Runnable hook) {
        if (mounts++ == 0) failed = false;
        if (lifecycle == null || failed) return;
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
        if (--mounts == 0) cleanup(device::dispose);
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
