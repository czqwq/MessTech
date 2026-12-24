/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.object;

import java.util.List;
import java.util.Objects;

import li.cil.oc2.api.bus.device.ItemDevice;
import li.cil.oc2.api.bus.device.io.IOBusContext;
import li.cil.oc2.api.bus.device.io.IODevice;
import li.cil.oc2.api.bus.device.io.IOMethod;
import li.cil.oc2.api.bus.device.rpc.RPCBusContext;
import li.cil.oc2.api.bus.device.rpc.RPCDevice;
import li.cil.oc2.api.bus.device.rpc.RPCMethodGroup;

/** A target carrying {@link Callback} and/or {@link IOCallback} methods. */
public final class ObjectDevice implements RPCDevice, IODevice, ItemDevice {

    private final Object object;
    private final String typeName;
    private final List<RPCMethodGroup> methods;
    private final List<IOMethod> ioMethods;
    private final String ioName;

    public ObjectDevice(Object object) {
        this(object, null);
    }

    public ObjectDevice(Object object, String typeName) {
        this.object = Objects.requireNonNull(object, "object");
        this.typeName = typeName == null ? Callbacks.getTypeName(object) : typeName;
        if (this.typeName.isEmpty()) throw new IllegalArgumentException("Expected a device type name");
        methods = Callbacks.collectMethods(object);
        ioMethods = IOCallbacks.collectMethods(object);
        ioName = ioMethods.isEmpty() ? "" : IOCallbacks.getName(object);
    }

    @Override
    public String getTypeName() {
        return typeName;
    }

    @Override
    public Object getCallbacks() {
        return object;
    }

    @Override
    public List<RPCMethodGroup> getMethodGroups() {
        return methods;
    }

    @Override
    public String getIOName() {
        return ioName;
    }

    @Override
    public List<IOMethod> getIOMethods() {
        return ioMethods;
    }

    @Override
    public void mount(RPCBusContext context) {
        if (object instanceof LifecycleAwareDevice target) target.onDeviceMounted(context);
    }

    @Override
    public void unmount(RPCBusContext context) {
        if (object instanceof LifecycleAwareDevice target) target.onDeviceUnmounted(context);
    }

    @Override
    public void mountIO(IOBusContext context) {
        if (object instanceof LifecycleAwareDevice target) target.onIODeviceMounted(context);
    }

    @Override
    public void unmountIO(IOBusContext context) {
        if (object instanceof LifecycleAwareDevice target) target.onIODeviceUnmounted(context);
    }

    @Override
    public void dispose() {
        if (object instanceof LifecycleAwareDevice target) target.onDeviceDisposed();
    }
}
