/* SPDX-License-Identifier: MIT */

package li.cil.oc2.io;

import java.io.IOException;

import li.cil.oc2.MachineHost;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.vm.MountContext;

/** Mounts the same OC2 byte protocol on a RISC-V MMIO window or the Z80 I/O bus. */
public final class MlapiBus {

    private MlapiBus() {}

    /** Validate an add-on before publication, including its short name when it supplies MLAPI callbacks. */
    public static boolean hasCallbacks(RpcDevice device) {
        if (IOFunction.of(device.callbacks())
            .isEmpty()) return false;
        IODeviceRegistry.nameOf(device);
        return true;
    }

    /** Call on the server thread during board construction, before RISC-V device-tree generation. */
    public static void mount(MountContext context) throws IOException {
        MachineHost host = context.host();
        IODeviceBusAdapter adapter = new IODeviceBusAdapter(cost -> host.consumeEnergy(cost, false));
        context.onClose(adapter::close);
        context.state(adapter);
        if (context.z80()) {
            // The Z80 board already owns the global device enumerator.
            context.mlapi(adapter, adapter.getInterrupt());
        } else {
            IODeviceBusWindow window = new IODeviceBusWindow(adapter);
            context.mlapi(window, adapter.getInterrupt());
            context.state(window);
        }
        Runnable refresh = () -> adapter.rebuild(host.rpcDevices());
        refresh.run();
        context.onBusChanged(refresh);
        context.onStep(cycles -> adapter.step());
        context.onTick(adapter::tick);
    }
}
