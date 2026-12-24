/* SPDX-License-Identifier: MIT */

package li.cil.oc2.vm;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import li.cil.oc2.Config;
import li.cil.oc2.MachineHost;
import li.cil.sedna.api.Board;
import li.cil.sedna.api.Interrupt;
import li.cil.sedna.api.device.MemoryMappedDevice;
import li.cil.sedna.api.device.rtc.RealTimeCounter;
import li.cil.sedna.api.memory.MemoryMap;
import li.cil.sedna.api.memory.MemoryRangeAllocationStrategy;
import li.cil.sedna.riscv.R5Board;
import li.cil.sedna.z80.Z80Board;

/**
 * One boot's device map. All registration, lifecycle callbacks and world access happen on the server thread.
 * Only step callbacks execute on the VM worker. The two sides never operate on this map concurrently.
 */
public final class MountContext implements AutoCloseable {

    private static final Logger LOG = LogManager.getLogger(MountContext.class);

    // Keep the ranges in R5Architecture. In particular /dev/vda must be the first internal drive.
    private static final long MLAPI_BASE = 0x10000000L;
    static final long SLOT_BASE = 0x20000000L;
    static final long SLOT_STRIDE = 0x1000L;
    static final long BUS_BASE = 0x30000000L;
    static final int FLASH_SIZE = 8 * 1024;

    private static long allocated;
    private long reservation;
    private boolean closed;
    private final MachineHost host;
    private final Board board;
    private int nextInterrupt;
    private int claimed;
    private byte[] firmware;

    final VMDevices extensions = new VMDevices(this);
    final List<Supplier<String>> identities = new ArrayList<>();
    final List<State> states = new ArrayList<>();
    private final List<AutoCloseable> cleanup = new ArrayList<>();
    private final List<Action> saving = new ArrayList<>();
    private final List<Action> ticking = new ArrayList<>();
    private final List<IntConsumer> stepping = new ArrayList<>();
    private final List<Runnable> busChanges = new ArrayList<>();

    MountContext(MachineHost host, Board board) {
        this.host = host;
        this.board = board;
        // Zero is reserved. The Z80 MLAPI owns interrupt 1, RISC-V also has two RTCs, RPC, UART, 9P and syscon.
        nextInterrupt = z80() ? 2 : 8;
        state(board);
    }

    public MachineHost host() {
        return host;
    }

    Board board() {
        return board;
    }

    /** Add-ons are mounted last. All lower interrupt lines already belong to board and slot devices. */
    boolean claimInterrupt(int id) {
        if (id < 1 || id >= board.getInterruptCount()) throw new IllegalArgumentException("Invalid interrupt");
        if (id < nextInterrupt || (claimed & (1 << id)) != 0) return false;
        claimed |= 1 << id;
        identity("irq/" + id);
        return true;
    }

    public boolean z80() {
        return board instanceof Z80Board;
    }

    public MemoryMap memory() {
        return board.getMemoryMap();
    }

    public RealTimeCounter clock() {
        return board instanceof Z80Board z80Board ? z80Board.getCpu() : ((R5Board) board).getCpu();
    }

    public void reserve(int bytes) throws IOException {
        synchronized (MountContext.class) {
            if (closed || bytes < 0 || bytes > Config.maxAllocatedMemory - allocated) {
                throw new Failure("insufficient_memory");
            }
            reservation += bytes;
            allocated += bytes;
        }
    }

    public void firmware(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0 || bytes.length > FLASH_SIZE) {
            throw new Failure("missing_firmware");
        }
        // Internal media are mounted first and take precedence over external flash drives.
        if (firmware == null) {
            System.arraycopy(bytes, 0, firmwareBuffer(), 0, bytes.length);
        }
    }

    /** A saved Z80 ROM can be restored after the boot cartridge has been removed. */
    byte[] firmwareBuffer() throws IOException {
        if (firmware == null) {
            reserve(FLASH_SIZE);
            firmware = new byte[FLASH_SIZE];
        }
        return firmware;
    }

    byte[] firmware() throws IOException {
        if (firmware == null && extensions.hasFirmwareLoader()) return firmwareBuffer();
        if (firmware == null) throw new Failure("missing_firmware");
        return firmware;
    }

    public long add(int slot, MemoryMappedDevice device, @Nullable Interrupt irq) throws IOException {
        if (irq != null) {
            if (nextInterrupt >= board.getInterruptCount()) throw new Failure("device_does_not_fit");
            irq.set(nextInterrupt++, board.getInterruptController());
        }
        if (board instanceof Z80Board z80Board) {
            int port = z80Board.addPortDevice(device)
                .orElseThrow(() -> new Failure("device_does_not_fit"));
            identify(device, port, irq);
            return port;
        } else {
            R5Board r5 = (R5Board) board;
            OptionalLong target = slot >= 0 ? OptionalLong.of(SLOT_BASE + slot * SLOT_STRIDE)
                : r5.getAllocationStrategy()
                    .findMemoryRange(
                        device,
                        MemoryRangeAllocationStrategy.getMemoryMapIntersectionProvider(memory()),
                        BUS_BASE);
            long address = target.orElseThrow(() -> new Failure("device_does_not_fit"));
            if (slot >= 0 && (address >= BUS_BASE || device.getLength() > SLOT_STRIDE)
                || !r5.addDevice(address, device)) {
                throw new Failure("device_does_not_fit");
            }
            identify(device, address, irq);
            return address;
        }
    }

    public void mlapi(MemoryMappedDevice device, Interrupt irq) throws IOException {
        irq.set(z80() ? 1 : 6, board.getInterruptController());
        if (board instanceof Z80Board z80Board) {
            int port = z80Board.addPortDevice(device)
                .orElseThrow(() -> new Failure("device_does_not_fit"));
            identify(device, port, irq);
        } else {
            if (!((R5Board) board).addDevice(MLAPI_BASE, device)) throw new Failure("device_does_not_fit");
            identify(device, MLAPI_BASE, irq);
        }
    }

    private void identify(MemoryMappedDevice device, long address, @Nullable Interrupt irq) {
        identity(
            device.getClass()
                .getName() + "/"
                + address
                + "/"
                + device.getLength()
                + "/"
                + (irq == null ? 0 : irq.id));
    }

    /** Stable hardware IDs are checked before restoring the first CPU or device register. */
    public void identity(String id) {
        identity(() -> id);
    }

    public void identity(Supplier<String> id) {
        identities.add(id);
    }

    /** Register a Ceres-serializable device in deterministic order for in-place state restoration. */
    public void state(Object device) {
        state(device, device);
    }

    /** Protect a snapshot with the same monitor as an external event producer. Only one lock is held at a time. */
    public void state(Object device, Object lock) {
        states.add(new State(device, lock));
    }

    record State(Object device, Object lock) {}

    public void onSave(Action action) {
        saving.add(action);
    }

    public void onTick(Action action) {
        ticking.add(action);
    }

    public void onStep(IntConsumer action) {
        stepping.add(action);
    }

    public void onBusChanged(Runnable action) {
        busChanges.add(action);
    }

    public void onClose(AutoCloseable action) {
        cleanup.add(action);
    }

    void save() throws IOException {
        for (Action action : saving) action.run();
    }

    void tick(boolean busChanged) throws IOException {
        if (busChanged) {
            for (Runnable action : busChanges) {
                if (closed) return;
                action.run();
            }
        }
        for (Action action : ticking) {
            // A device callback can power the computer off or remove its own host.
            if (closed) return;
            action.run();
        }
    }

    void step(int cycles) {
        for (int i = 0; i < stepping.size(); i++) stepping.get(i)
            .accept(cycles);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            for (int i = cleanup.size() - 1; i >= 0; i--) {
                try {
                    cleanup.get(i)
                        .close();
                } catch (Exception | LinkageError e) {
                    LOG.error("Failed to unmount a VM device", e);
                }
            }
        } finally {
            synchronized (MountContext.class) {
                allocated -= reservation;
                reservation = 0;
            }
        }
    }

    @FunctionalInterface
    public interface Action {

        void run() throws IOException;
    }

    /** A user-facing boot failure. Pass the suffix of a gui.oc2.computer.error localization key. */
    public static class Failure extends IOException {

        private static final long serialVersionUID = 1L;

        public Failure(String code) {
            super("gui.oc2.computer.error." + code);
        }
    }

    /** A temporary resource conflict during mount. Other operations handle this as an ordinary failure. */
    public static final class Retry extends Failure {

        private static final long serialVersionUID = 1L;

        public Retry(String code) {
            super(code);
        }
    }
}
