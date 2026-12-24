/* SPDX-License-Identifier: MIT */

package li.cil.oc2.vm;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import li.cil.ceres.BinarySerialization;
import li.cil.oc2.MachineHost;
import li.cil.oc2.fs.BuiltinFileSystem;
import li.cil.oc2.io.MlapiBus;
import li.cil.oc2.rpc.RpcBus;
import li.cil.sedna.Sedna;
import li.cil.sedna.api.Board;
import li.cil.sedna.api.Interrupt;
import li.cil.sedna.api.device.MemoryMappedDevice;
import li.cil.sedna.api.device.rtc.RealTimeCounter;
import li.cil.sedna.device.bus.DeviceEnumerator;
import li.cil.sedna.device.flash.FlashMemoryDevice;
import li.cil.sedna.device.memory.ByteBufferMemory;
import li.cil.sedna.device.rtc.GoldfishRTC;
import li.cil.sedna.device.rtc.SystemTimeRealTimeCounter;
import li.cil.sedna.device.serial.UART16550A;
import li.cil.sedna.device.virtio.VirtIOConsoleDevice;
import li.cil.sedna.device.virtio.VirtIOFileSystemDevice;
import li.cil.sedna.memory.MemoryMaps;
import li.cil.sedna.riscv.R5Board;
import li.cil.sedna.z80.BootRomLatch;
import li.cil.sedna.z80.Z80Board;

/**
 * OC2's R5 and Z80 board layouts. Keep port numbers, interrupt lines and boot conventions in sync with
 * the firmware. CPU registers, board peripherals and RAM are saved together outside Minecraft chunk NBT.
 */
final class GuestBoard implements AutoCloseable {

    private static final int SNAPSHOT_VERSION = 2;
    private static final int ENUMERATOR_PORT = 0xE0;
    private static final String BOOT_ARGUMENTS = "root=/dev/vda rw uio_pdrv_genirq.of_id=oc2,mlapi";

    final MountContext context;
    final int frequency;
    private final Board board;
    private final List<ByteBuffer> ram = new ArrayList<>();
    private final GameClock clock = new GameClock();
    private final UART16550A uart = new UART16550A();
    private final VmConsole console = new VmConsole();
    private byte[] bootRom;
    private boolean initialized;

    GuestBoard(MachineHost host, boolean z80, int frequency) {
        Sedna.initialize();
        this.frequency = frequency;
        if (z80) {
            Z80Board z = new Z80Board();
            z.getCpu()
                .setFrequency(frequency);
            board = z;
        } else {
            R5Board r5 = new R5Board();
            r5.setFirmwareSize(MountContext.FLASH_SIZE);
            r5.getCpu()
                .setFrequency(frequency);
            board = r5;
        }
        context = new MountContext(host, board);
        context.identity(
            host.machineId()
                .toString());
        context.identity(Integer.toString(frequency));
        context.identity(
            board.getClass()
                .getName());
    }

    void addMemory(int size) throws IOException {
        if (size <= 0 || (size & 3) != 0) throw new MountContext.Failure("insufficient_memory");
        context.reserve(size);
        final ByteBuffer buffer;
        try {
            buffer = ByteBuffer.allocateDirect(size);
        } catch (OutOfMemoryError error) {
            throw new MountContext.Failure("insufficient_memory");
        }
        ByteBufferMemory memory = new ByteBufferMemory(size, buffer);
        context.onClose(() -> {
            // Invalidate any TLB containing a native pointer before the direct allocation is released.
            board.getDeviceBus()
                .removeDevice(memory);
            memory.close();
        });
        if (!board.getDeviceBus()
            .addDevice(memory)
            .isPresent()) {
            throw new MountContext.Failure("insufficient_memory");
        }
        ram.add(buffer);
        context.identity("RAM/" + size);
    }

    void mountBuiltins() throws IOException {
        context.reserve(VmConsole.CAPACITY);
        if (board instanceof Z80Board z) {
            DeviceEnumerator enumerator = new DeviceEnumerator(
                z.getPortMap(),
                z.getDevices(),
                z.getInterruptController());
            if (!z.addPortDevice(ENUMERATOR_PORT, enumerator) || !z.addPortDevice(new BootRomLatch(z))
                .isPresent()
                || !z.addPortDevice(uart)
                    .isPresent()) {
                throw new MountContext.Failure("device_does_not_fit");
            }
            context.state(enumerator);
            context.state(uart);
            MlapiBus.mount(context);
        } else {
            R5Board r5 = (R5Board) board;
            MlapiBus.mount(context);
            GoldfishRTC wallClock = new GoldfishRTC(SystemTimeRealTimeCounter.get());
            GoldfishRTC gameClock = new GoldfishRTC(clock);
            VirtIOConsoleDevice rpc = new VirtIOConsoleDevice(
                context.memory(),
                "oc2.rpc.0",
                "oc2.blob.0",
                "oc2.event.0");
            VirtIOFileSystemDevice files = BuiltinFileSystem.create(context.memory());
            builtin(wallClock, wallClock.getInterrupt(), 1);
            builtin(gameClock, gameClock.getInterrupt(), 2);
            builtin(rpc, rpc.getInterrupt(), 3);
            builtin(uart, uart.getInterrupt(), 4);
            builtin(files, files.getInterrupt(), 5);
            // IRQ 6 is the MLAPI interrupt.
            r5.getSystemController()
                .getInterrupt()
                .set(7, r5.getInterruptController());
            r5.setStandardOutputDevice(uart);
            RpcBus.mount(context, rpc.getPort(0), rpc.getPort(1), rpc.getPort(2));
        }
    }

    private void builtin(MemoryMappedDevice device, Interrupt irq, int interrupt) throws IOException {
        irq.set(interrupt, board.getInterruptController());
        if (!board.getDeviceBus()
            .addDevice(device)
            .isPresent()) throw new MountContext.Failure("device_does_not_fit");
        context.state(device);
    }

    void boot() throws IOException {
        initialize(false);
    }

    private void initialize(boolean restoring) throws IOException {
        if (ram.isEmpty()) throw new MountContext.Failure("insufficient_memory");
        if (board instanceof Z80Board z) {
            bootRom = context.firmware();
            z.setBootRom(
                new FlashMemoryDevice(
                    ByteBuffer.wrap(bootRom)
                        .order(ByteOrder.LITTLE_ENDIAN),
                    true));
            // A re-mounted add-on may have restored its own registers from NBT before attaching.
            if (!restoring) z.reset();
            z.setRunning(true);
        } else {
            R5Board r5 = (R5Board) board;
            // The RISC-V firmware runs from RAM. A restored machine already has the exact bytes
            // that were running when the snapshot was saved, even after ejecting the flash module.
            byte[] firmware = restoring ? null : context.firmware();
            if (!restoring) r5.reset();
            r5.setBootArguments(BOOT_ARGUMENTS);
            try {
                r5.initialize();
                if (firmware != null) {
                    MemoryMaps.store(r5.getMemoryMap(), r5.getDefaultProgramStart(), ByteBuffer.wrap(firmware));
                }
            } catch (IllegalStateException | IOException e) {
                throw new MountContext.Failure("insufficient_memory");
            }
            r5.setRunning(true);
        }
        initialized = true;
    }

    boolean requestPower(boolean reboot) {
        if (board instanceof R5Board r5) {
            return reboot ? r5.getSystemController()
                .requestReset()
                : r5.getSystemController()
                    .requestPowerOff();
        }
        return false;
    }

    boolean restarting() {
        return board instanceof R5Board r5 && r5.isRestarting();
    }

    boolean halted() {
        return board instanceof R5Board r5 && r5.getCpu()
            .isHalted();
    }

    boolean running() {
        if (board instanceof Z80Board z) return z.isRunning() && !z.isHalted();
        return ((R5Board) board).isRunning() && !halted();
    }

    long instructions() {
        if (board instanceof Z80Board z) return z.getCpu()
            .getCycles();
        return ((R5Board) board).getCpu()
            .getInstructionsRetired();
    }

    void tick(long gameTime, boolean busChanged) throws IOException {
        clock.ticks = gameTime;
        context.tick(busChanged);
    }

    void step(int cycles) {
        context.extensions.resume(bootRom);
        board.step(cycles);
        context.step(cycles);
        console.transfer(uart);
    }

    void input(byte[] bytes) {
        console.input(bytes);
    }

    byte[] drain() {
        return console.drain();
    }

    boolean outputFull() {
        return console.outputFull();
    }

    void write(DataOutputStream out) throws IOException {
        out.writeInt(SNAPSHOT_VERSION);
        out.writeInt(context.identities.size());
        for (Supplier<String> id : context.identities) out.writeUTF(id.get());
        out.writeInt(context.states.size());
        // The boot latch can re-map the original ROM at any time. It is not part of shadow RAM,
        // and the flash currently in the drive may be empty or different from the one used at boot.
        if (context.z80()) out.write(context.firmware());
        for (MountContext.State state : context.states) {
            out.writeUTF(
                state.device()
                    .getClass()
                    .getName());
            synchronized (state.lock()) {
                BinarySerialization.serialize(out, state.device());
            }
        }
        console.write(out);
        byte[] chunk = new byte[64 * 1024];
        for (ByteBuffer bank : ram) {
            ByteBuffer source = bank.duplicate();
            source.clear();
            while (source.hasRemaining()) {
                int count = Math.min(chunk.length, source.remaining());
                source.get(chunk, 0, count);
                out.write(chunk, 0, count);
            }
        }
    }

    /**
     * A paused machine can be dismantled before its next boot. Its NBT pointer alone is insufficient proof
     * of ownership. Check the first, machine-specific identity and consume the image for SnapshotStore's CRC
     * validation without allocating RAM or running any device deserializers.
     */
    static void verifyOwner(DataInputStream in, UUID machine) throws IOException {
        readVersion(in);
        if (in.readInt() < 1 || !machine.toString()
            .equals(in.readUTF())) {
            throw new MountContext.Failure("state_lost");
        }
        byte[] chunk = new byte[64 * 1024];
        while (in.read(chunk) != -1) {
            // Drain the bounded stream.
        }
    }

    private static int readVersion(DataInputStream in) throws IOException {
        int version = in.readInt();
        if (version < 1 || version > SNAPSHOT_VERSION) throw new MountContext.Failure("state_lost");
        return version;
    }

    void read(DataInputStream in) throws IOException {
        int version = readVersion(in);
        if (in.readInt() != context.identities.size()) {
            throw new MountContext.Failure("state_lost");
        }
        for (Supplier<String> id : context.identities) {
            if (!in.readUTF()
                .equals(id.get())) throw new MountContext.Failure("state_lost");
        }
        if (in.readInt() != context.states.size()) throw new MountContext.Failure("state_lost");
        if (version >= 2 && context.z80()) in.readFully(context.firmwareBuffer());
        if (!initialized) initialize(true);
        for (MountContext.State state : context.states) {
            // Never load classes named by the save. Only restore objects we just mounted for this hardware.
            if (!in.readUTF()
                .equals(
                    state.device()
                        .getClass()
                        .getName()))
                throw new MountContext.Failure("state_lost");
            synchronized (state.lock()) {
                BinarySerialization.deserialize(in, state.device());
            }
        }
        console.read(in);
        byte[] chunk = new byte[64 * 1024];
        for (ByteBuffer bank : ram) {
            ByteBuffer target = bank.duplicate();
            target.clear();
            while (target.hasRemaining()) {
                int count = Math.min(chunk.length, target.remaining());
                in.readFully(chunk, 0, count);
                target.put(chunk, 0, count);
            }
        }
    }

    @Override
    public void close() {
        context.close();
    }

    private static final class GameClock implements RealTimeCounter {

        private long ticks;

        @Override
        public long getTime() {
            return ticks * 24L * 60 * 60;
        }

        @Override
        public int getFrequency() {
            return 24_000;
        }
    }
}
