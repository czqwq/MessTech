/* SPDX-License-Identifier: MIT */

package li.cil.oc2.io;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import li.cil.ceres.BinarySerialization;
import li.cil.oc2.api.bus.device.io.IODevice;
import li.cil.oc2.api.bus.device.io.IOInvocation;
import li.cil.oc2.api.bus.device.io.IOMethod;
import li.cil.oc2.api.bus.device.object.LifecycleAwareDevice;
import li.cil.oc2.api.bus.device.object.ObjectDevice;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.sedna.Sedna;
import li.cil.sedna.api.device.InterruptController;
import li.cil.sedna.api.devicetree.DeviceTree;
import li.cil.sedna.device.bus.DeviceEnumerator;
import li.cil.sedna.devicetree.DeviceTreeRegistry;
import li.cil.sedna.memory.SimpleMemoryMap;

/** Exercise OC2's guest-visible byte protocol with real Sedna enumeration and Ceres persistence. */
public class MlapiBusTest {

    private static final int SELECT = 0;
    private static final int FUNCTION = 1;
    private static final int DATA = 2;
    private static final int STATUS = 3;
    private static final int EVENTS = 4;
    private static final int EVENT_DATA = 5;

    private static final int BUSY = 1;
    private static final int READABLE = 2;
    private static final int ERROR = 0x80;
    private static final UUID ID = new UUID(0, 10);

    private final Device target = new Device();
    private final RpcDevice device = new RpcDevice(ID, "test", target, "label", "A", "TEST", "中文");
    private final Interrupts interrupts = new Interrupts();
    private IODeviceBusAdapter bus;
    private int energy = 2;

    @BeforeClass
    public static void initialize() {
        Sedna.initialize();
    }

    @Before
    public void connect() {
        bus = new IODeviceBusAdapter(amount -> {
            if (energy < amount) return false;
            energy -= amount;
            return true;
        });
        bus.getInterrupt()
            .set(1, interrupts);
        bus.rebuild(List.of(device));
    }

    @Test
    public void publicStreamsAndPendingCallsUseTheCurrentSlotPermission() {
        ExternalDevice peripheral = new ExternalDevice();
        AtomicBoolean allowed = new AtomicBoolean(true);
        RpcDevice binding = RpcDevice.external(ID, new ObjectDevice(peripheral), allowed::get, "left");
        bus.rebuild(List.of(binding));
        assertEquals(
            List.of("DICE", "left"),
            bus.getDescriptions()
                .get(0)
                .names());
        write(SELECT, 0);
        write(FUNCTION, 0);
        write(DATA, 0xFE);
        write(DATA, 0x01);
        write(STATUS, 1);
        assertEquals(BUSY, read(STATUS));
        bus.tick();
        assertEquals(READABLE, read(STATUS));
        assertEquals(0xFF, read(DATA));
        assertEquals(0x01, read(DATA));
        write(FUNCTION, 1);
        write(STATUS, 1);
        allowed.set(false);
        bus.tick();
        assertError(1);
        assertEquals(2, energy);
        assertEquals(1, peripheral.calls);
        bus.close();
        assertFalse(peripheral.context.sendEvent(1, 0));
        assertEquals(1, peripheral.disposals);
    }

    @Test
    public void programmableMethodsConsumeEnergyOnlyOnceAndNeverRedirectAfterReplacement() {
        Programmable first = new Programmable();
        RpcDevice binding = RpcDevice.external(ID, first, () -> true);
        bus.rebuild(List.of(binding));
        assertEquals(1, first.mounts);
        write(SELECT, 0);
        write(FUNCTION, 42);
        write(DATA, 10);
        write(STATUS, 1);
        assertEquals(BUSY, read(STATUS));
        bus.rebuild(List.of(binding.withAlias("new")));
        bus.tick();
        assertEquals(READABLE, read(STATUS));
        assertEquals(11, read(DATA));
        assertEquals(1, first.mounts);
        assertEquals(1, first.calls);
        assertEquals(1, energy);
        write(FUNCTION, 42);
        write(DATA, 7);
        write(STATUS, 1);
        write(EVENTS, 1);
        assertTrue(first.context.sendEvent(1, 2));
        Programmable replacement = new Programmable();
        bus.rebuild(List.of(RpcDevice.external(ID, replacement, () -> true)));
        assertEquals(0xFF, read(EVENT_DATA));
        assertFalse(first.context.sendEvent(1, 2));
        assertTrue(replacement.context.sendEvent(3, 4));
        assertEquals(0, read(EVENT_DATA));
        assertEquals(3, read(EVENT_DATA));
        bus.tick();
        assertError(1);
        assertEquals(1, first.unmounts);
        assertEquals(1, first.calls);
        assertEquals(0, replacement.calls);
        assertEquals(1, energy);
        bus.close();
        assertEquals(1, replacement.unmounts);
    }

    @Test
    public void invalidExternalShortNamesAndCodesAreRejectedBeforeDiscovery() {
        assertThrows(IllegalArgumentException.class, () -> RpcDevice.external(ID, new ObjectDevice(new Object() {

            @li.cil.oc2.api.bus.device.object.IOCallback(0)
            public void noShortName() {}
        }, "bad"), () -> true));
        assertThrows(IllegalArgumentException.class, () -> RpcDevice.external(ID, new ObjectDevice(new Object() {

            @li.cil.oc2.api.bus.device.object.IOCallback(0xFF)
            public void reserved() {}
        }, "bad"), () -> true));
    }

    @Test
    public void discoverRiscVWindowAndResumeMidName() throws Exception {
        SimpleMemoryMap memory = new SimpleMemoryMap();
        IODeviceBusWindow window = new IODeviceBusWindow(bus);
        assertTrue(memory.addDevice(0x10000000L, window));
        DeviceTree node = DeviceTreeRegistry.visit(DeviceTreeRegistry.create(memory), memory, window);
        assertEquals("/oc2-mlapi@10000000", node.getPath());
        assertTrue(
            node.toString()
                .contains("oc2,mlapi"));
        assertEquals(2, memory.load(0x10000011L, 0)); // SEDBUS and TEST
        memory.store(0x10000012L, 1, 0);
        assertEquals(0x80, memory.load(0x10000013L, 0));
        assertEquals(0, memory.load(0x10000014L, 0));
        assertEquals('T', memory.load(0x10000017L, 0));
        IODeviceBusWindow restored = new IODeviceBusWindow(bus);
        BinarySerialization.deserialize(BinarySerialization.serialize(window), restored);
        assertEquals('E', restored.load(0x17, 0));
        assertEquals(
            List.of("TEST", "A", "label"),
            bus.getDescriptions()
                .get(0)
                .names());
    }

    @Test
    public void z80EnumeratorProvidesBytePortAndInterruptVector() throws Exception {
        SimpleMemoryMap ports = new SimpleMemoryMap();
        DeviceEnumerator enumerator = new DeviceEnumerator(ports, List.of(bus), irq -> 2 * irq);
        assertTrue(ports.addDevice(0xE0, enumerator));
        assertTrue(ports.addDevice(0x18, bus));
        assertEquals(2, ports.load(0xE1, 0));
        ports.store(0xE2, 1, 0);
        assertEquals(0x80, ports.load(0xE3, 0));
        assertEquals(0x18, ports.load(0xE5, 0));
        assertEquals(2, ports.load(0xE6, 0));
        ports.store(0x18, ports.load(0xE4, 0), 0);
        ports.store(0x19, 1, 0);
        ports.store(0x1A, 0xFF, 0);
        ports.store(0x1A, 0xFE, 0);
        ports.store(0x1B, 1, 0);
        assertEquals(READABLE, ports.load(0x1B, 0));
        assertEquals(0, ports.load(0x1A, 0));
        assertEquals(255, ports.load(0x1A, 0));
        assertEquals(0, ports.load(0x1B, 0));
        ports.store(0x19, 3, 0);
        for (byte value : new byte[] { 1, 2, 3, (byte) 0xFE, 'Z', 0, 'X' }) ports.store(0x1A, value, 0);
        ports.store(0x1B, 1, 0);
        for (int value : new int[] { 'Z', 0x01, 0x02, 0x03, 0xFE }) assertEquals(value, ports.load(0x1A, 0));
        assertEquals(0, ports.load(0x1B, 0));
    }

    @Test
    public void saveBeforeAndAfterSynchronizedCallDoesNotRepeatSideEffects() {
        write(SELECT, 0);
        write(FUNCTION, 2);
        write(STATUS, 1);
        assertEquals(BUSY, read(STATUS));
        assertEquals(2, energy);
        restore();
        assertEquals(BUSY, read(STATUS));
        bus.tick();
        assertEquals(0, energy);
        restore();
        bus.tick();
        assertEquals(1, target.calls);
        assertEquals(READABLE, read(STATUS));
        assertEquals(1, read(DATA));
        write(FUNCTION, 2);
        write(STATUS, 1);
        bus.tick();
        assertError(5);
        assertEquals(1, target.calls);
    }

    @Test
    public void abortedCallsDrainButDiscardTheirResult() {
        write(SELECT, 0);
        write(FUNCTION, 2);
        write(STATUS, 1);
        write(STATUS, 0);
        write(FUNCTION, 1);
        write(DATA, 42);
        assertEquals(BUSY, read(STATUS));
        bus.tick();
        assertEquals(0, read(STATUS));
        assertEquals(0, read(DATA));
    }

    @Test
    public void rescanCannotRedirectPendingCall() {
        write(SELECT, 0);
        Device other = new Device();
        RpcDevice lowerId = new RpcDevice(new UUID(0, 1), "test", other);
        bus.rebuild(List.of(device, lowerId));
        write(FUNCTION, 2);
        write(STATUS, 1);
        bus.rebuild(List.of(lowerId));
        bus.tick();
        assertError(1);
        assertEquals(0, other.calls);
        assertEquals(2, energy);
    }

    @Test
    public void fullItemRegistryNameRemainsASecondaryMlapiName() {
        RpcDevice redstone = new RpcDevice(ID, "redstone", new Redstone(), "oc2:redstone_interface_card");
        bus.rebuild(List.of(redstone));
        assertEquals(
            1,
            bus.getDescriptions()
                .size());
        assertEquals(
            List.of("REDSTN", "oc2:redstone_interface_card"),
            bus.getDescriptions()
                .get(0)
                .names());
        assertEquals(
            ID.toString(),
            bus.getDescriptions()
                .get(0)
                .id());
        assertEquals(
            0,
            bus.getDescriptions()
                .get(0)
                .attributes());
    }

    @Test
    public void selectionFollowsIdentityWhileAliasesAndIndicesChange() {
        write(SELECT, 0);
        RpcDevice alias = new RpcDevice(new UUID(0, 20), "test", target, "right");
        RpcDevice other = new RpcDevice(new UUID(0, 1), "test", new Device());
        bus.rebuild(List.of(alias, other, device, new RpcDevice(ID, "empty", new Object(), "left")));
        assertEquals(
            2,
            bus.getDescriptions()
                .size());
        assertEquals(
            List.of("TEST", "A", "label", "left", "right"),
            bus.getDescriptions()
                .get(1)
                .names());
        write(FUNCTION, 2);
        write(STATUS, 1);
        bus.tick();
        assertEquals(1, target.calls);
    }

    @Test
    public void eventInterruptAndPartialRecordSurviveSnapshotAndRemoval() {
        assertFalse(target.context.sendEvent(1, 2));
        write(EVENTS, 3);
        assertTrue(target.context.sendEvent(7, 0x1234));
        assertTrue(target.context.sendEvent(8, 0x5678));
        assertFalse(
            bus.getInterrupt()
                .isRaised());
        bus.step();
        assertTrue(
            bus.getInterrupt()
                .isRaised());
        assertEquals(0, read(EVENT_DATA));
        restore();
        assertTrue(
            bus.getInterrupt()
                .isRaised());
        IOBusContext stale = target.context;
        bus.rebuild(List.of());
        assertNull(target.context);
        assertFalse(stale.sendEvent(0, 0));
        assertEquals(7, read(EVENT_DATA));
        assertEquals(0x34, read(EVENT_DATA));
        assertEquals(0x12, read(EVENT_DATA));
        assertFalse(
            bus.getInterrupt()
                .isRaised());
        assertEquals(0xFF, read(EVENT_DATA));
    }

    @Test
    public void eventOverflowIsStickyUntilAcknowledged() {
        write(EVENTS, 1);
        for (int i = 0; i < 16; ++i) assertTrue(target.context.sendEvent(i, 0));
        assertFalse(target.context.sendEvent(42, 0));
        assertEquals(0xC1, read(EVENTS));
        write(EVENTS, 1);
        assertEquals(0x81, read(EVENTS));
        assertThrows(IllegalArgumentException.class, () -> target.context.sendEvent(0x100, 0));
        assertThrows(IllegalArgumentException.class, () -> target.context.sendEvent(0, 0x10000));
        bus.reset();
        assertEquals(0, read(EVENTS));
        assertEquals(0xFF, read(EVENT_DATA));
    }

    @Test
    public void badArgumentsUnknownMethodsAndBufferLimitsFailClosed() {
        write(SELECT, 0);
        write(FUNCTION, 1);
        write(DATA, 0x45);
        write(STATUS, 1);
        assertError(5);
        write(FUNCTION, 1);
        for (int i = 0; i < 257; i++) write(DATA, i);
        assertError(5);
        write(FUNCTION, 0xFF);
        assertError(2);
        write(FUNCTION, 99);
        write(STATUS, 1);
        assertError(2);
        write(SELECT, 0xFF);
        write(FUNCTION, 2);
        write(STATUS, 1);
        assertError(1);
    }

    @Test
    public void callbacksAreExplicitAndValidatedBeforeUse() {
        assertTrue(
            IOFunction.of(new Object())
                .isEmpty());
        assertThrows(IllegalArgumentException.class, () -> IOFunction.of(new Object() {

            @IOCallback(255)
            public void reserved() {}
        }));
        assertThrows(IllegalArgumentException.class, () -> IOFunction.of(new Object() {

            @IOCallback(value = 1, synchronize = false, energy = 1)
            public void invalidCharge() {}
        }));
        assertThrows(IllegalArgumentException.class, () -> IOFunction.of(new Object() {

            @IOCallback(1)
            public void invalidType(String input) {}
        }));
        assertThrows(IllegalArgumentException.class, () -> IOFunction.of(new Object() {

            @IOCallback(1)
            public void first() {}

            @IOCallback(1)
            public void duplicate() {}
        }));
    }

    @Test
    public void deviceListUsesBoundedByteIndices() {
        List<RpcDevice> devices = new ArrayList<>();
        for (int i = 0; i < 300; i++) devices.add(new RpcDevice(new UUID(0, i), "test", new Device()));
        bus.rebuild(devices);
        assertEquals(
            254,
            bus.getDescriptions()
                .size());
        assertEquals(
            253,
            bus.getDescriptions()
                .get(253)
                .attributes());
    }

    private void restore() {
        ByteBuffer data = BinarySerialization.serialize(bus);
        bus.close();
        connect();
        BinarySerialization.deserialize(data, bus);
        bus.step();
    }

    private void assertError(int code) {
        assertEquals(ERROR, read(STATUS));
        assertEquals(code, read(DATA));
    }

    private void write(int register, int value) {
        bus.store(register, value, 0);
    }

    private int read(int register) {
        return (int) bus.load(register, 0);
    }

    @li.cil.oc2.api.bus.device.object.IODeviceDescription(name = "DICE")
    private static final class ExternalDevice implements LifecycleAwareDevice {

        private li.cil.oc2.api.bus.device.io.IOBusContext context;
        private int disposals;
        private int calls;

        @li.cil.oc2.api.bus.device.object.IOCallback(value = 0, synchronize = false)
        public void increment(li.cil.oc2.api.bus.device.io.IOInputStream input,
            li.cil.oc2.api.bus.device.io.IOOutputStream output) throws IOException {
            calls++;
            output.writeU16(input.readU16() + 1);
        }

        @li.cil.oc2.api.bus.device.object.IOCallback(value = 1, energy = 2)
        public void charge() {
            calls++;
        }

        @Override
        public void onIODeviceMounted(li.cil.oc2.api.bus.device.io.IOBusContext value) {
            context = value;
        }

        @Override
        public void onDeviceDisposed() {
            disposals++;
        }
    }

    @IODeviceDescription(name = "REDSTN")
    private static final class Redstone {

        @IOCallback(0)
        public void read() {}
    }

    private static final class Programmable implements IODevice {

        li.cil.oc2.api.bus.device.io.IOBusContext context;
        int calls;
        int mounts;
        int unmounts;

        @Override
        public String getIOName() {
            return "INPUT";
        }

        @Override
        public void mountIO(li.cil.oc2.api.bus.device.io.IOBusContext context) {
            this.context = context;
            mounts++;
        }

        @Override
        public void unmountIO(li.cil.oc2.api.bus.device.io.IOBusContext context) {
            unmounts++;
        }

        @Override
        public List<IOMethod> getIOMethods() {
            return List.of(new IOMethod() {

                @Override
                public int getCode() {
                    return 42;
                }

                @Override
                public boolean isSynchronized() {
                    return true;
                }

                @Override
                public void invoke(IOInvocation invocation) throws IOException {
                    if (!invocation.consumeEnergy(1)) throw new IllegalStateException();
                    calls++;
                    invocation.getOutput()
                        .write(
                            invocation.getInput()
                                .read() + 1);
                }
            });
        }
    }

    @IODeviceDescription(name = "TEST")
    private static final class Device implements IOEventSource {

        private IOBusContext context;
        private int calls;

        @IOCallback(value = 1, synchronize = false)
        public void increment(IOInputStream args, IOOutputStream out) throws IOException {
            out.writeU16(args.readU16() + 1);
        }

        @IOCallback(value = 2, energy = 2)
        public void useEnergy(IOOutputStream out) throws IOException {
            out.writeU8(++calls);
        }

        @IOCallback(value = 3, synchronize = false)
        public void exchange(IOInputStream args, IOOutputStream out) throws IOException {
            long value = args.readU32();
            assertEquals(0xFE030201L, value);
            out.writeString(args.readString());
            out.writeU32(value);
        }

        @Override
        public void mountIO(IOBusContext value) {
            context = value;
        }

        @Override
        public void unmountIO(IOBusContext value) {
            if (context == value) context = null;
        }
    }

    private static final class Interrupts implements InterruptController {

        private int raised;

        @Override
        public void raiseInterrupts(int mask) {
            raised |= mask;
        }

        @Override
        public void lowerInterrupts(int mask) {
            raised &= ~mask;
        }

        @Override
        public int getRaisedInterrupts() {
            return raised;
        }
    }
}
