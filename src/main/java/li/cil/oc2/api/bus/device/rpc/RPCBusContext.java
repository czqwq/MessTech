/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.rpc;

/** A single connection to a computer. The context becomes inactive before unmount. */
public interface RPCBusContext {

    /** Queues a guest event from any thread. Returns false if detached or the bounded queue is full. */
    boolean sendEvent(String type, Object data);
}
