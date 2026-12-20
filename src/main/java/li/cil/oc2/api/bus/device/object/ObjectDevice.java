/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.object;

import java.util.Locale;
import java.util.Objects;

import li.cil.oc2.api.bus.device.ItemDevice;

/** A target carrying {@link Callback} and/or {@link IOCallback} methods. */
public final class ObjectDevice implements ItemDevice {

    private final Object object;
    private final String typeName;

    public ObjectDevice(Object object) {
        this(object, null);
    }

    public ObjectDevice(Object object, String typeName) {
        this.object = Objects.requireNonNull(object, "object");
        this.typeName = typeName == null ? typeNameOf(object.getClass()) : typeName;
        if (this.typeName.isEmpty()) throw new IllegalArgumentException("Expected a device type name");
    }

    private static String typeNameOf(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            RPCDeviceDescription description = current.getAnnotation(RPCDeviceDescription.class);
            if (description != null && !description.typeName()
                .isEmpty()) return description.typeName();
        }
        String name = type.getSimpleName()
            .replaceFirst("(VM|RPC)?Device$", "");
        if (name.isEmpty()) {
            IODeviceDescription io = type.getAnnotation(IODeviceDescription.class);
            name = io == null ? type.getSimpleName() : io.name();
        }
        return name.replaceAll("([a-z])([A-Z])", "$1_$2")
            .toLowerCase(Locale.ROOT);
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
    public void dispose() {
        if (object instanceof LifecycleAwareDevice target) target.onDeviceDisposed();
    }
}
