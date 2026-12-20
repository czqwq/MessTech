/* SPDX-License-Identifier: MIT */

package li.cil.oc2.serial;

import java.io.IOException;
import java.util.function.Consumer;

import net.minecraft.item.ItemStack;

import li.cil.oc2.ethernet.NetworkDevices;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcMethod;
import li.cil.oc2.vm.MountContext;

/** Persistent callback target for one slot. A bus rescan must not detach the running UART. */
@IODeviceDescription(name = "SERIAL")
public final class SerialCard {

    private volatile long baseAddress;
    private volatile int address;
    private volatile BufferedSerialDevice port;
    private volatile SerialLine line;

    void mount(MountContext context, int slot, ItemStack stack) throws IOException {
        int sideMask = SerialDevices.sideMask(stack);
        address = SerialDevices.ensureAddress(stack);
        if (address < 0) throw new MountContext.Failure("device_does_not_fit");
        BufferedSerialDevice uart = new BufferedSerialDevice();
        baseAddress = context.add(slot, uart, uart.getInterrupt());
        SerialLine bus = new SerialLine(
            uart,
            context.host()
                .world()::getTotalWorldTime,
            SerialFrame.macOf(address));
        context.identity("serial:" + slot + ":" + address + ":" + sideMask);
        context.state(uart);
        context.state(bus);
        Consumer<byte[]> send = NetworkDevices
            .attach(context, side -> (sideMask & (1 << side.ordinal())) != 0, bus::writeEthernetFrame);
        context.onTick(() -> {
            byte[] frame = bus.frameForTick();
            if (frame != null) send.accept(frame);
        });
        context.onClose(() -> {
            if (line == bus) {
                line = null;
                port = null;
                baseAddress = 0;
            }
        });
        port = uart;
        line = bus;
    }

    @RpcMethod
    public int getAddress() {
        return address;
    }

    @RpcMethod
    public int getBaudRate() {
        BufferedSerialDevice uart = port;
        return uart != null ? uart.getBaudRate() : 0;
    }

    @RpcMethod
    public int getOverrunCount() {
        SerialLine bus = line;
        return bus != null ? bus.getOverrunCount() : 0;
    }

    @RpcMethod
    public int getRxErrorCount() {
        SerialLine bus = line;
        return bus != null ? bus.getRxErrorCount() : 0;
    }

    @RpcMethod
    public int getTxErrorCount() {
        SerialLine bus = line;
        return bus != null ? bus.getTxErrorCount() : 0;
    }

    @RpcMethod
    public int getNoiseCount() {
        SerialLine bus = line;
        return bus != null ? bus.getNoiseCount() : 0;
    }

    @RpcMethod
    public long getBaseAddress() {
        return baseAddress;
    }

    @IOCallback(value = 1, synchronize = false)
    public void getAddress(IOOutputStream results) throws IOException {
        results.writeU8(getAddress());
    }

    @IOCallback(value = 2, synchronize = false)
    public void getBaudRate(IOOutputStream results) throws IOException {
        results.writeU32(getBaudRate());
    }

    @IOCallback(value = 3, synchronize = false)
    public void getOverrunCount(IOOutputStream results) throws IOException {
        results.writeU16(Math.min(0xFFFF, getOverrunCount()));
    }

    @IOCallback(value = 4, synchronize = false)
    public void getRxErrorCount(IOOutputStream results) throws IOException {
        results.writeU16(Math.min(0xFFFF, getRxErrorCount()));
    }

    @IOCallback(value = 5, synchronize = false)
    public void getTxErrorCount(IOOutputStream results) throws IOException {
        results.writeU16(Math.min(0xFFFF, getTxErrorCount()));
    }

    @IOCallback(value = 6, synchronize = false)
    public void getNoiseCount(IOOutputStream results) throws IOException {
        results.writeU16(Math.min(0xFFFF, getNoiseCount()));
    }

    @IOCallback(value = 7, synchronize = false)
    public void getBaseAddress(IOOutputStream results) throws IOException {
        // The MLAPI returns the 8-bit Z80 I/O port, HLAPI returns the full memory address.
        results.writeU8((int) getBaseAddress() & 0xFF);
    }
}
