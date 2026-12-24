/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device;

import net.minecraft.nbt.NBTTagCompound;

import li.cil.oc2.api.bus.device.object.Callbacks;

/**
 * A callback-based peripheral. Implement directly for custom adapters, or return an
 * {@link li.cil.oc2.api.bus.device.object.ObjectDevice} from a device provider.
 */
public interface Device {

    /** High-level type name visible in the guest device list. */
    default String getTypeName() {
        return Callbacks.getTypeName(getCallbacks());
    }

    /** The object containing public annotated methods. Stable for the lifetime of this device. */
    default Object getCallbacks() {
        return this;
    }

    /** Private state in the host's world save. Never sent to a client as part of a card stack. */
    default NBTTagCompound serializeNBT() {
        return new NBTTagCompound();
    }

    /** Invoked on the server before mounting this device, after importing any portable state. */
    default void deserializeNBT(NBTTagCompound tag) {}

    /** Called after removal and the last bus has detached. Suspending the VM does not remove a device. */
    default void dispose() {}
}
