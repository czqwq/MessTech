/* SPDX-License-Identifier: MIT */

package li.cil.oc2.vm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

import com.google.common.eventbus.Subscribe;

import li.cil.oc2.Config;
import li.cil.oc2.MachineHost;
import li.cil.oc2.api.bus.device.vm.FirmwareLoader;
import li.cil.oc2.api.bus.device.vm.VMDeviceLoadResult;
import li.cil.oc2.api.bus.device.vm.context.VMContext;
import li.cil.oc2.api.bus.device.vm.event.VMInitializationException;
import li.cil.oc2.api.bus.device.vm.event.VMInitializingEvent;
import li.cil.oc2.api.bus.device.vm.event.VMPausingEvent;
import li.cil.oc2.api.bus.device.vm.event.VMResumedRunningEvent;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.sedna.api.memory.MemoryMap;
import li.cil.sedna.device.flash.FlashMemoryDevice;
import li.cil.sedna.device.serial.UART16550A;
import li.cil.sedna.riscv.R5MemoryRangeAllocationStrategy;

public class VMDeviceTest {

    @Test
    public void firmwareInitializesRomOrRamOnceAndResumesWithoutOverwritingRegisters() throws IOException {
        for (boolean z80 : new boolean[] { true, false }) {
            TestLoader loader = new TestLoader();
            RpcDevice binding = binding(1, loader);
            byte[] image;
            try (GuestBoard vm = boot(z80, binding)) {
                vm.step(200);
                vm.step(200);
                assertTrue(vm.instructions() > 0);
                assertEquals(1, loader.starts);
                assertEquals(1, loader.resumes);
                assertEquals(z80 ? 0 : 0x80000000L, loader.start);
                assertThrows(IllegalStateException.class, () -> loader.bootMemory.load(0, 0));
                vm.context.extensions.pause();
                vm.context.extensions.pause();
                assertEquals(1, loader.pauses);
                image = save(vm);
            }
            assertEquals(1, loader.unmounts);
            try (GuestBoard vm = board(z80)) {
                vm.context.extensions.mount(Collections.singletonList(binding));
                vm.read(new DataInputStream(new ByteArrayInputStream(image)));
                long cycles = vm.instructions();
                vm.step(200);
                assertTrue(vm.instructions() > cycles);
                assertEquals(1, loader.starts);
                assertEquals(2, loader.resumes);
                vm.context.extensions.pause();
            }
            assertEquals(2, loader.unmounts);
        }
    }

    @Test
    public void checkpointBeforeFirstSliceStillInitializesOnResume() throws IOException {
        TestLoader loader = new TestLoader();
        RpcDevice binding = binding(1, loader);
        byte[] image;
        try (GuestBoard vm = boot(true, binding)) {
            image = save(vm);
        }
        assertEquals(0, loader.starts);
        try (GuestBoard vm = board(true)) {
            vm.context.extensions.mount(Collections.singletonList(binding));
            vm.read(new DataInputStream(new ByteArrayInputStream(image)));
            vm.step(200);
            assertEquals(1, loader.starts);
            assertTrue(vm.instructions() > 0);
            vm.context.extensions.pause();
        }
    }

    @Test
    public void failedMountReleasesClaimsAndOnlyUnmountsSuccessfulDevices() throws IOException {
        TestLoader first = new TestLoader();
        TestLoader second = new TestLoader();
        RpcDevice a = binding(1, first);
        RpcDevice b = binding(2, second);
        second.result = VMDeviceLoadResult.fail();
        try (GuestBoard vm = board(true)) {
            assertThrows(MountContext.Retry.class, () -> vm.context.extensions.mount(Arrays.asList(b, a)));
        }
        assertEquals(1, first.unmounts);
        assertEquals(0, second.unmounts);
        second.result = VMDeviceLoadResult.fail()
            .asPermanent();
        try (GuestBoard vm = board(true)) {
            MountContext.Failure failure = assertThrows(
                MountContext.Failure.class,
                () -> vm.context.extensions.mount(Collections.singletonList(b)));
            assertFalse(failure instanceof MountContext.Retry);
        }
        second.result = VMDeviceLoadResult.success();
        try (GuestBoard vm = board(true)) {
            vm.context.extensions.mount(Arrays.asList(b, a, a.withAlias("duplicate")));
        }
        assertEquals(2, first.unmounts);
        assertEquals(1, second.unmounts);
    }

    @Test
    public void sharedPhysicalDeviceCannotBeMountedTwiceAndRemovalInvalidatesTheBus() throws IOException {
        TestLoader loader = new TestLoader();
        RpcDevice binding = binding(1, loader);
        try (GuestBoard first = boot(false, binding); GuestBoard second = board(false)) {
            assertThrows(
                MountContext.Retry.class,
                () -> second.context.extensions.mount(Collections.singletonList(binding)));
            assertTrue(first.context.extensions.unchanged(Collections.singletonList(binding.withAlias("other"))));
            assertFalse(first.context.extensions.unchanged(Collections.emptyList()));
            loader.present = false;
            assertFalse(first.context.extensions.present());
        }
        loader.present = true;
        try (GuestBoard third = boot(false, binding)) {
            assertTrue(third.context.extensions.present());
        }
    }

    @Test
    public void failedInitializationStopsBeforeTheFirstInstruction() throws IOException {
        TestLoader loader = new TestLoader();
        loader.failInitialization = true;
        try (GuestBoard vm = boot(true, binding(1, loader))) {
            assertThrows(VMInitializationException.class, () -> vm.step(200));
            assertEquals(0, vm.instructions());
            assertEquals(0, loader.resumes);
        }
    }

    @Test
    public void unloadingAQueuedGuestDoesNotWaitBehindAnotherCpuOrStartItsDevices() throws Exception {
        int previous = Config.workerCount;
        TestLoader active = new TestLoader();
        TestLoader queued = new TestLoader();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        active.onInitialize = () -> {
            started.countDown();
            try {
                assertTrue(release.await(15, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                throw new AssertionError(interrupted);
            }
        };
        Config.workerCount = 1;
        try (GuestBoard a = boot(true, binding(1, active)); GuestBoard b = boot(false, binding(2, queued))) {
            VmRunner first = new VmRunner(a);
            VmRunner second = new VmRunner(b);
            first.submit();
            try {
                assertTrue(started.await(15, TimeUnit.SECONDS));
                second.submit();
                second.join();
                assertEquals(0, queued.starts);
                assertEquals(0, b.instructions());
            } finally {
                release.countDown();
                first.join();
                second.join();
            }
            assertEquals(1, active.starts);
            a.context.extensions.pause();
            // After a server restart, the cancelled device must still initialize once, on a fresh worker.
            VmRunner.shutdown();
            CountDownLatch resumed = new CountDownLatch(1);
            queued.onInitialize = resumed::countDown;
            second.submit();
            try {
                assertTrue(resumed.await(15, TimeUnit.SECONDS));
            } finally {
                second.join();
            }
            assertEquals(1, queued.starts);
            assertTrue(b.instructions() > 0);
            b.context.extensions.pause();
        } finally {
            Config.workerCount = previous;
            VmRunner.shutdown();
        }
    }

    @Test
    public void scopedAllocatorsRespectReservedLinesSlotAddressesAndPortWindows() throws IOException {
        for (boolean z80 : new boolean[] { true, false }) {
            try (GuestBoard vm = board(z80); VMDeviceContext scope = new VMDeviceContext(vm.context, 3)) {
                assertFalse(scope.claimInterrupt(1));
                int irq = scope.claimInterrupt()
                    .getAsInt();
                assertFalse(scope.claimInterrupt(irq));
                assertThrows(IllegalArgumentException.class, () -> scope.raiseInterrupts(2));
                assertTrue(scope.claimMemory(20));
                assertThrows(IllegalArgumentException.class, () -> scope.claimMemory(-1));
                long address = scope.getDeviceRangeAllocator()
                    .claimMemoryRange(new UART16550A())
                    .getAsLong();
                assertEquals(z80 ? 0L : MountContext.SLOT_BASE + 3 * MountContext.SLOT_STRIDE, address);
                assertFalse(
                    scope.getDeviceRangeAllocator()
                        .claimMemoryRange(address, new UART16550A()));
                assertFalse(
                    scope.getDeviceRangeAllocator()
                        .claimMemoryRange(0x100000000L, new UART16550A()));
                if (z80) assertFalse(
                    scope.getDeviceRangeAllocator()
                        .claimMemoryRange(255, new UART16550A()));
                scope.freeze();
                assertThrows(IllegalStateException.class, scope::claimInterrupt);
                MemoryMap memory = scope.getMemoryMap();
                scope.close();
                assertThrows(IllegalStateException.class, () -> memory.load(0, 0));
                assertThrows(
                    IllegalStateException.class,
                    () -> scope.getClock()
                        .getTime());
                assertThrows(IllegalStateException.class, () -> scope.raiseInterrupts(1 << irq));
            }
        }
    }

    @Test
    public void lastAlignedDeviceRangeFitsExactly() {
        R5MemoryRangeAllocationStrategy strategy = new R5MemoryRangeAllocationStrategy();
        long start = R5MemoryRangeAllocationStrategy.DEVICE_MEMORY_LAST - 4095;
        FlashMemoryDevice device = new FlashMemoryDevice(4096);
        assertEquals(
            start,
            strategy.findMemoryRange(device, range -> Optional.empty(), start)
                .getAsLong());
        assertFalse(
            strategy.findMemoryRange(device, range -> Optional.empty(), start + 1)
                .isPresent());
    }

    private static GuestBoard board(boolean z80) throws IOException {
        MachineHost host = (MachineHost) Proxy.newProxyInstance(
            MachineHost.class.getClassLoader(),
            new Class<?>[] { MachineHost.class },
            (ignored, method, args) -> {
                if ("machineId".equals(method.getName())) return new UUID(0, 123);
                throw new AssertionError(method.getName());
            });
        GuestBoard vm = new GuestBoard(host, z80, 4_000_000);
        vm.addMemory(65536);
        return vm;
    }

    private static GuestBoard boot(boolean z80, RpcDevice binding) throws IOException {
        GuestBoard vm = board(z80);
        try {
            vm.context.extensions.mount(Collections.singletonList(binding));
            vm.boot();
            return vm;
        } catch (IOException | RuntimeException | Error failure) {
            vm.close();
            throw failure;
        }
    }

    private static RpcDevice binding(int index, TestLoader loader) {
        return RpcDevice.external(new UUID(0, index), loader, index, () -> loader.present, () -> loader.present);
    }

    private static byte[] save(GuestBoard vm) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        vm.write(new DataOutputStream(bytes));
        return bytes.toByteArray();
    }

    public static final class TestLoader implements FirmwareLoader {

        private VMDeviceLoadResult result = VMDeviceLoadResult.success();
        private boolean present = true;
        private boolean failInitialization;
        private Runnable onInitialize;
        private int starts, resumes, pauses, unmounts;
        private MemoryMap bootMemory;
        private long start;

        @Override
        public String getTypeName() {
            return "loader";
        }

        @Override
        public VMDeviceLoadResult mount(VMContext context) {
            context.getEventBus()
                .register(this);
            context.getInterruptAllocator()
                .claimInterrupt()
                .getAsInt();
            return result;
        }

        @Override
        public void unmount() {
            unmounts++;
        }

        @Subscribe
        public void initialize(VMInitializingEvent event) throws IOException {
            starts++;
            if (failInitialization) throw new VMInitializationException();
            if (onInitialize != null) onInitialize.run();
            bootMemory = event.memory();
            start = event.programStartAddress();
            // JR -2 or J 0, an infinite loop in the boot ROM or at the RISC-V entry point.
            if (start == 0) {
                bootMemory.store(0, 0x18, 0);
                bootMemory.store(1, 0xFE, 0);
            } else bootMemory.store(start, 0x6F, 2);
        }

        @Subscribe
        public void resume(VMResumedRunningEvent event) {
            resumes++;
        }

        @Subscribe
        public void pause(VMPausingEvent event) {
            pauses++;
        }
    }
}
