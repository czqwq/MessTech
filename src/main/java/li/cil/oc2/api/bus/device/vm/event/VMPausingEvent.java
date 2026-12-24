/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.vm.event;

/**
 * Fired when the VM is about to pause, typically before state is persisted.
 * <p>
 * Allows devices that offer interaction to external code-flow to suspend
 * such interactions until {@link VMResumedRunningEvent} is fired. This is required
 * if such interactions may modify VM state, to prevent corrupting data being
 * serialized asynchronously.
 * <p>
 * In the 1.7.10 port this runs on the server thread after the current CPU slice finishes.
 * Pause any asynchronous device work before returning.
 */
public final class VMPausingEvent {
}
