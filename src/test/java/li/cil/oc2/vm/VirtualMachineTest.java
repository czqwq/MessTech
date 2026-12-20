/* SPDX-License-Identifier: MIT */

package li.cil.oc2.vm;

import static org.junit.Assert.assertArrayEquals;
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
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import li.cil.oc2.Config;
import li.cil.oc2.MachineHost;
import li.cil.sedna.api.Sizes;
import li.cil.sedna.api.device.serial.SerialDevice;

public class VirtualMachineTest {

    private static final UUID MACHINE = new UUID(0, 42);

    @Test
    public void riscvRegistersAndPhysicalMemoryResumeTogether() throws IOException {
        // Increment the word at 0x80000100. The reset vector jumps into the flash image copied to 0x80000000.
        byte[] firmware = ByteBuffer.allocate(24)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x00000097) // auipc ra, 0
            .putInt(0x10008093) // addi ra, ra, 256
            .putInt(0x0000A103) // lw sp, 0(ra)
            .putInt(0x00110113) // addi sp, sp, 1
            .putInt(0x0020A023) // sw sp, 0(ra)
            .putInt(0xFF9FF06F) // j -8
            .array();
        checkResume(false, firmware, 0x80000100L, Sizes.SIZE_32_LOG2);
    }

    @Test
    public void z80BootRomAndShadowedRamResumeTogether() throws IOException {
        // LD HL,9000h / INC (HL) / JR -3
        byte[] firmware = { 0x21, 0, (byte) 0x90, 0x34, 0x18, (byte) 0xFD };
        checkResume(true, firmware, 0x9000, Sizes.SIZE_8_LOG2);
    }

    private static void checkResume(boolean z80, byte[] firmware, long address, int width) throws IOException {
        try (GuestBoard live = board(z80, MACHINE);
            GuestBoard restored = board(z80, MACHINE);
            GuestBoard other = board(z80, new UUID(0, 43))) {
            for (GuestBoard vm : new GuestBoard[] { live, restored, other }) {
                vm.addMemory(64 * 1024);
                vm.context.firmware(firmware);
                vm.boot();
            }
            live.step(1000);
            long count = live.context.memory()
                .load(address, width);
            assertTrue(count > 0);
            long instructions = live.instructions();
            byte[] image = save(live);
            restored.read(input(image));
            assertEquals(instructions, restored.instructions());
            assertEquals(
                count,
                restored.context.memory()
                    .load(address, width));
            live.step(137);
            restored.step(137);
            assertEquals(live.instructions(), restored.instructions());
            assertEquals(
                live.context.memory()
                    .load(address, width),
                restored.context.memory()
                    .load(address, width));
            assertTrue(
                restored.context.memory()
                    .load(address, width) > count);
            assertThrows(MountContext.Failure.class, () -> other.read(input(image)));
            assertEquals(
                0,
                other.context.memory()
                    .load(address, width));
        }
    }

    @Test
    public void changedMediumCannotRestoreOldDeviceState() throws IOException {
        try (GuestBoard vm = board(true, MACHINE)) {
            String[] medium = { "first" };
            vm.context.identity(() -> medium[0]);
            vm.addMemory(64 * 1024);
            vm.context.firmware(new byte[] { 0x76 });
            vm.boot();
            byte[] image = save(vm);
            medium[0] = "second";
            MountContext.Failure failure = assertThrows(MountContext.Failure.class, () -> vm.read(input(image)));
            assertEquals("gui.oc2.computer.error.state_lost", failure.getMessage());
        }
    }

    @Test
    public void rejectsAbsentAndOversizeFirmwareAndMissingRam() throws IOException {
        try (GuestBoard vm = board(false, MACHINE)) {
            assertThrows(MountContext.Failure.class, vm::boot);
            vm.addMemory(64 * 1024);
            assertThrows(MountContext.Failure.class, vm::boot);
            assertThrows(MountContext.Failure.class, () -> vm.context.firmware(new byte[8193]));
        }
    }

    @Test
    public void suspendedImageMustBelongToTheMachineBeforeItCanBeDiscarded() throws IOException {
        try (GuestBoard vm = board(true, MACHINE)) {
            vm.addMemory(64 * 1024);
            vm.context.firmware(new byte[] { 0x76 });
            vm.boot();
            byte[] image = save(vm);
            DataInputStream stream = input(image);
            GuestBoard.verifyOwner(stream, MACHINE);
            assertEquals(-1, stream.read());
            assertThrows(MountContext.Failure.class, () -> GuestBoard.verifyOwner(input(image), new UUID(0, 43)));
        }
    }

    @Test
    public void memoryIsSharedAcrossGuestsAndReleasedOnceEvenOnBootFailure() throws IOException {
        long previous = Config.maxAllocatedMemory;
        try (GuestBoard first = board(true, MACHINE); GuestBoard second = board(true, new UUID(0, 43))) {
            Config.maxAllocatedMemory = 65536 + MountContext.FLASH_SIZE;
            first.addMemory(65536);
            first.context.firmware(new byte[] { 0x76 });
            // External flash is ignored if the internal firmware has already been selected.
            first.context.firmware(new byte[] { 0 });
            assertEquals(0x76, first.context.firmware()[0]);
            assertThrows(MountContext.Failure.class, () -> second.addMemory(65536));
            first.close();
            first.close();
            assertThrows(MountContext.Failure.class, () -> first.context.reserve(1));
            second.addMemory(65536);
            second.context.firmware(new byte[] { 0x76 });
            assertThrows(MountContext.Failure.class, () -> second.context.reserve(1));
        } finally {
            Config.maxAllocatedMemory = previous;
        }
    }

    @Test
    public void invalidReferencesCannotTurnAResumeIntoABlankBoot() {
        VirtualMachine vm = new VirtualMachine(idleHost());
        NBTTagCompound saved = new NBTTagCompound();
        saved.setBoolean("powered", true);
        NBTTagCompound reference = new NBTTagCompound();
        for (String id : new String[] { "", "../world", "1-2-3-4-5" }) {
            reference.setString("id", id);
            saved.setTag("snapshot", reference);
            vm.read(saved);
            assertFalse(vm.isStarting());
            assertEquals("gui.oc2.computer.error.state_lost", vm.error());
        }
        saved.removeTag("snapshot");
        vm.read(saved);
        assertTrue(vm.isStarting());
    }

    @Test
    public void deferredResumeSurvivesDormantChunkRoundTripWithoutOpeningAWorld() {
        VirtualMachine vm = new VirtualMachine(idleHost());
        NBTTagCompound saved = new NBTTagCompound();
        NBTTagCompound reference = new NBTTagCompound();
        reference.setString("id", MACHINE.toString());
        saved.setTag("snapshot", reference);
        saved.setString("error", "gui.oc2.computer.error.insufficient_memory");
        vm.read(saved);
        assertFalse(vm.isStarting());
        vm.dispose();
        NBTTagCompound pending = new NBTTagCompound();
        vm.write(pending);
        assertEquals(reference, pending.getTag("snapshot"));
        assertFalse(pending.getBoolean("powered"));
        vm.read(pending);
        vm.start();
        vm.dispose();
        vm.write(pending);
        assertTrue(pending.getBoolean("powered"));
        assertEquals(reference, pending.getTag("snapshot"));
        assertEquals("", pending.getString("error"));
    }

    private static MachineHost idleHost() {
        return (MachineHost) Proxy.newProxyInstance(
            MachineHost.class.getClassLoader(),
            new Class<?>[] { MachineHost.class },
            (ignored, method, args) -> switch (method.getName()) {
            case "busError" -> "";
            case "changed" -> null;
            default -> throw new AssertionError(method.getName());
            });
    }

    @Test
    public void serialBuffersSurviveBackpressureAndWrapWithoutTruncatingPackets() throws IOException {
        VmConsole console = new VmConsole();
        Loopback uart = new Loopback();
        int half = VmConsole.CAPACITY / 2;
        byte[] first = new byte[half];
        for (int i = 0; i < first.length; i++) first[i] = (byte) i;
        console.input(first);
        uart.limit = half - 2;
        console.transfer(uart);
        console.input(new byte[] { 11, 12, 13 });
        console.input(new byte[half]);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        console.write(new DataOutputStream(bytes));
        VmConsole resumed = new VmConsole();
        resumed.read(input(bytes.toByteArray()));
        uart.limit = 8;
        resumed.transfer(uart);
        assertTrue(resumed.outputFull());
        assertArrayEquals(first, resumed.drain());
        resumed.transfer(uart);
        assertArrayEquals(new byte[] { 11, 12, 13 }, resumed.drain());
        assertThrows(MountContext.Failure.class, () -> resumed.read(input(new byte[] { -1, -1, -1, -1 })));
    }

    private static GuestBoard board(boolean z80, UUID id) {
        MachineHost host = (MachineHost) Proxy.newProxyInstance(
            MachineHost.class.getClassLoader(),
            new Class<?>[] { MachineHost.class },
            (ignored, method, args) -> {
                if ("machineId".equals(method.getName())) return id;
                throw new AssertionError(method.getName());
            });
        return new GuestBoard(host, z80, 4_000_000);
    }

    private static byte[] save(GuestBoard vm) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        vm.write(new DataOutputStream(output));
        return output.toByteArray();
    }

    private static DataInputStream input(byte[] bytes) {
        return new DataInputStream(new ByteArrayInputStream(bytes));
    }

    private static final class Loopback implements SerialDevice {

        private final ByteBuffer buffer = ByteBuffer.allocate(VmConsole.CAPACITY);
        private int limit;
        private int cursor;

        @Override
        public int read() {
            return cursor < buffer.position() ? buffer.get(cursor++) & 255 : -1;
        }

        @Override
        public boolean canPutByte() {
            return limit > 0;
        }

        @Override
        public void putByte(byte value) {
            buffer.put(value);
            limit--;
        }
    }
}
