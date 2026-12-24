/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.vm;

import li.cil.oc2.api.bus.device.Device;
import li.cil.oc2.api.bus.device.vm.context.InterruptAllocator;
import li.cil.oc2.api.bus.device.vm.context.VMContext;
import li.cil.sedna.api.device.MemoryMappedDevice;

/**
 * Allows adding {@link MemoryMappedDevice}s directly to the underlying
 * virtual machine.
 * <p>
 * This is a more low-level approach than the RPC callback API. Devices
 * implemented through this interface will require explicit driver support
 * in the guest system.
 * <p>
 * To listen to lifecycle events of the VM and the device, register to the event
 * bus provided via {@link VMContext#getEventBus()} in {@link #mount(VMContext)}.
 * <p>
 * In this port, physical mappings are established at boot and restored before the first CPU
 * slice. Altering the set of memory-mapped devices requires a power cycle. Persist the state
 * of custom devices via the NBT methods on {@link Device}.
 * <p>
 * Note that if any other {@link VMDevice} fails mounting, all mounted devices are immediately
 * unmounted again. They are not disposed: the mount may be retried, and disposing would drop
 * device state that may still be needed/useful.
 *
 * @see li.cil.oc2.api.bus.device.provider.BlockDeviceProvider
 * @see li.cil.oc2.api.bus.device.provider.ItemDeviceProvider
 */
public interface VMDevice extends Device {

    /**
     * Called to start this device.
     * <p>
     * This is called when the connected virtual machine starts or resumes.
     * <p>
     * Register {@link MemoryMappedDevice}s and claim interrupts via the
     * {@link InterruptAllocator} made available through the {@code context}.
     * <p>
     * If loading cannot complete, e.g. because resources cannot be allocated,
     * return {@link VMDeviceLoadResult#fail()}. The virtual machine will periodically
     * try again to load failed devices. The virtual machine will only start
     * or resume after all devices have successfully loaded.
     *
     * @param context the virtual machine context.
     * @return the result of this mount attempt.
     */
    VMDeviceLoadResult mount(VMContext context);

    /**
     * Called to pause this device.
     * <p>
     * Called when the connected virtual machine is suspended (chunk unload/server stopped/...).
     * <p>
     * Also called when the connected virtual machine stops or the device is removed.
     */
    void unmount();
}
