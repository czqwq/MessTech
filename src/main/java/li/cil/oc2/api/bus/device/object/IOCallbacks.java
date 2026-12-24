/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.object;

import java.util.List;

import li.cil.oc2.api.bus.device.io.IOMethod;
import li.cil.oc2.io.MlapiBus;
import li.cil.sedna.api.device.bus.DeviceDescription;

/** Mid-level callback discovery. The object may inherit the short name from a parent class. */
public final class IOCallbacks {

    private IOCallbacks() {}

    public static List<IOMethod> collectMethods(Object object) {
        List<IOMethod> methods = MlapiBus.collectPublicMethods(object);
        if (!methods.isEmpty()) getName(object);
        return methods;
    }

    public static boolean hasMethods(Object object) {
        return MlapiBus.hasPublicMethods(Callbacks.typeOf(object));
    }

    public static String getName(Object object) {
        for (Class<?> type = Callbacks.typeOf(object); type != null; type = type.getSuperclass()) {
            IODeviceDescription definition = type.getAnnotation(IODeviceDescription.class);
            if (definition == null) continue;
            String name = definition.name();
            if (name.length() <= IODeviceDescription.MAX_NAME_LENGTH && DeviceDescription.isValidName(name)) {
                return name;
            }
            throw new IllegalArgumentException("Invalid MLAPI name on " + type.getName());
        }
        throw new IllegalArgumentException(
            "Missing @IODeviceDescription on " + Callbacks.typeOf(object)
                .getName());
    }
}
