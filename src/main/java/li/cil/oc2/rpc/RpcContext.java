/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.util.UUID;

import li.cil.oc2.MachineHost;
import li.cil.oc2.api.bus.device.rpc.RPCBusContext;

/** The connection between one device and one machine. An unmounted connection no longer delivers events. */
public final class RpcContext implements RPCBusContext {

    private final UUID id;
    private volatile RpcBus bus;

    RpcContext(UUID id, RpcBus bus) {
        this.id = id;
        this.bus = bus;
    }

    public UUID deviceId() {
        return id;
    }

    public MachineHost host() {
        RpcBus current = bus;
        if (current == null) throw new IllegalStateException("device is no longer connected");
        return current.host();
    }

    public boolean consumeEnergy(int amount) {
        if (amount < 0) throw new IllegalArgumentException("negative energy amount");
        return host().consumeEnergy(amount, false);
    }

    @Override
    public boolean sendEvent(String type, Object data) {
        RpcBus current = bus;
        return current != null && current.sendEvent(id, type, data);
    }

    void detach() {
        bus = null;
    }
}
