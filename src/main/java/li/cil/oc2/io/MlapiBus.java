/* SPDX-License-Identifier: MIT */

package li.cil.oc2.io;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import li.cil.oc2.MachineHost;
import li.cil.oc2.api.bus.device.io.IODevice;
import li.cil.oc2.api.bus.device.io.IOMethod;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.vm.MountContext;

/** Mounts the same OC2 byte protocol on a RISC-V MMIO window or the Z80 I/O bus. */
public final class MlapiBus {

    private MlapiBus() {}

    public static boolean hasPublicMethods(Class<?> type) {
        return IOFunction.hasPublicMethods(type);
    }

    public static List<IOMethod> collectPublicMethods(Object target) {
        List<IOMethod> result = new ArrayList<>();
        IOFunction.of(target)
            .forEach((code, function) -> {
                IOMethod method = function.bind(code, target);
                if (method != null) result.add(method);
            });
        return Collections.unmodifiableList(result);
    }

    /** Snapshot a provider's methods once. Never call it from an emulated CPU thread during enumeration. */
    public static final class Methods {

        final Map<Integer, IOFunction> functions;
        final String name;

        public Methods(RpcDevice device) {
            functions = device.externalDevice() instanceof IODevice io ? IOFunction.fromMethods(io.getIOMethods())
                : IOFunction.of(device.callbacks());
            name = functions.isEmpty() ? "" : IODeviceRegistry.nameOf(device);
        }

        public boolean isEmpty() {
            return functions.isEmpty();
        }
    }

    /** Call on the server thread during board construction, before RISC-V device-tree generation. */
    public static void mount(MountContext context) throws IOException {
        MachineHost host = context.host();
        IODeviceBusAdapter adapter = new IODeviceBusAdapter(cost -> host.consumeEnergy(cost, false));
        context.onClose(adapter::close);
        context.state(adapter, adapter.eventLock());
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
