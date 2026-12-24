/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.object;

import java.util.List;
import java.util.Locale;

import li.cil.oc2.api.bus.device.rpc.RPCMethodGroup;
import li.cil.oc2.rpc.RpcCallbacks;

/** The same public callback discovery used by the built-in block and block entity providers. */
public final class Callbacks {

    private Callbacks() {}

    public static List<RPCMethodGroup> collectMethods(Object object) {
        return RpcCallbacks.collect(object, true);
    }

    /** Accepts a class or an instance. Only OC2's public {@link Callback} qualifies. */
    public static boolean hasMethods(Object object) {
        return RpcCallbacks.hasPublicMethods(typeOf(object));
    }

    public static String getTypeName(Object object) {
        Class<?> type = typeOf(object);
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

    static Class<?> typeOf(Object object) {
        return object instanceof Class<?>type ? type : object.getClass();
    }
}
