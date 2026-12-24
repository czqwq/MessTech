/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.vm.context;

/**
 * Allows registering for VM lifecycle events.
 *
 * @see li.cil.oc2.api.bus.device.vm.event.VMInitializingEvent
 * @see li.cil.oc2.api.bus.device.vm.event.VMPausingEvent
 * @see li.cil.oc2.api.bus.device.vm.event.VMResumedRunningEvent
 */
public interface VMLifecycleEventBus {

    /**
     * Registers a Guava {@link com.google.common.eventbus.Subscribe} subscriber during mount.
     *
     * @param subscriber the object to subscribe methods of.
     */
    void register(Object subscriber);
}
