/* SPDX-License-Identifier: MIT */

package li.cil.oc2.vm;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

import li.cil.oc2.api.bus.device.vm.context.InterruptAllocator;
import li.cil.oc2.api.bus.device.vm.context.MemoryAllocator;
import li.cil.oc2.api.bus.device.vm.context.MemoryRangeAllocator;
import li.cil.oc2.api.bus.device.vm.context.VMContext;
import li.cil.oc2.api.bus.device.vm.context.VMLifecycleEventBus;
import li.cil.oc2.api.bus.device.vm.context.VMRuntime;
import li.cil.sedna.api.DeviceBus;
import li.cil.sedna.api.device.InterruptController;
import li.cil.sedna.api.device.MemoryMappedDevice;
import li.cil.sedna.api.device.rtc.RealTimeCounter;
import li.cil.sedna.api.memory.MappedMemoryRange;
import li.cil.sedna.api.memory.MemoryAccessException;
import li.cil.sedna.api.memory.MemoryMap;
import li.cil.sedna.api.memory.MemoryRange;
import li.cil.sedna.api.memory.MemoryRangeAllocationStrategy;
import li.cil.sedna.z80.Z80Board;

/** Capabilities granted to one add-on during one mount. Keeping an old handle never grants access to the next VM. */
final class VMDeviceContext implements VMContext, InterruptAllocator, InterruptController, VMRuntime, MemoryAllocator,
    VMLifecycleEventBus, AutoCloseable {

    private Thread server = Thread.currentThread();
    private final List<MemoryMappedDevice> devices = new ArrayList<>();
    private final MemoryRangeAllocator memory = new Ranges(false);
    private final MemoryRangeAllocator ports = new Ranges(true);
    private final GuestMemory map;
    private final int slot;
    private volatile MountContext context;
    private int interrupts;
    private boolean frozen;

    private final RealTimeCounter clock = new RealTimeCounter() {

        @Override
        public long getTime() {
            return live().clock()
                .getTime();
        }

        @Override
        public int getFrequency() {
            return live().clock()
                .getFrequency();
        }
    };

    VMDeviceContext(MountContext context, int slot) {
        this.context = context;
        this.slot = slot;
        map = new GuestMemory(context.memory());
    }

    private MountContext live() {
        MountContext current = context;
        if (current == null) throw new IllegalStateException("VM device is unmounted");
        return current;
    }

    private MountContext mounting() {
        if (Thread.currentThread() != server || frozen) throw new IllegalStateException("Only valid during mount");
        return live();
    }

    void freeze() {
        frozen = true;
    }

    @Override
    public MemoryMap getMemoryMap() {
        return map;
    }

    @Override
    public InterruptController getInterruptController() {
        return this;
    }

    @Override
    public MemoryRangeAllocator getMemoryRangeAllocator() {
        return memory;
    }

    @Override
    public MemoryRangeAllocator getDeviceRangeAllocator() {
        return live().z80() ? ports : memory;
    }

    @Override
    public InterruptAllocator getInterruptAllocator() {
        return this;
    }

    @Override
    public MemoryAllocator getMemoryAllocator() {
        return this;
    }

    @Override
    public VMRuntime getRuntime() {
        return this;
    }

    @Override
    public RealTimeCounter getClock() {
        return clock;
    }

    @Override
    public VMLifecycleEventBus getEventBus() {
        return this;
    }

    @Override
    public void register(Object subscriber) {
        mounting().extensions.register(subscriber);
    }

    @Override
    public void join() {
        if (Thread.currentThread() != server) throw new IllegalStateException("Not the VM's server thread");
        live().host()
            .machine()
            .join();
    }

    @Override
    public boolean claimMemory(int bytes) {
        if (bytes < 0) throw new IllegalArgumentException("Negative VM memory claim");
        try {
            mounting().reserve(bytes);
            return true;
        } catch (IOException unavailable) {
            return false;
        }
    }

    @Override
    public boolean claimInterrupt(int id) {
        if (!mounting().claimInterrupt(id)) return false;
        interrupts |= 1 << id;
        return true;
    }

    @Override
    public OptionalInt claimInterrupt() {
        for (int id = mounting().board()
            .getInterruptCount() - 1; id > 0; id--) {
            if (claimInterrupt(id)) return OptionalInt.of(id);
        }
        return OptionalInt.empty();
    }

    private InterruptController controller(int mask) {
        MountContext current = live();
        if ((mask & ~interrupts) != 0) throw new IllegalArgumentException("Unclaimed VM interrupt");
        return current.board()
            .getInterruptController();
    }

    @Override
    public Object getIdentity() {
        return controller(0).getIdentity();
    }

    @Override
    public void raiseInterrupts(int mask) {
        controller(mask).raiseInterrupts(mask);
    }

    @Override
    public void lowerInterrupts(int mask) {
        controller(mask).lowerInterrupts(mask);
    }

    @Override
    public int getRaisedInterrupts() {
        return controller(0).getRaisedInterrupts() & interrupts;
    }

    @Override
    public void close() {
        MountContext current = context;
        if (current == null) return;
        context = null;
        server = null;
        map.close();
        if (interrupts != 0) current.board()
            .getInterruptController()
            .lowerInterrupts(interrupts);
        // Both Z80 buses remove the device and any port window wrapping it.
        for (MemoryMappedDevice device : devices) current.board()
            .getDeviceBus()
            .removeDevice(device);
        devices.clear();
        // Memory and IRQ reservations last until the enclosing MountContext closes after all devices unmount.
    }

    private final class Ranges implements MemoryRangeAllocator {

        private final boolean port;

        Ranges(boolean port) {
            this.port = port;
        }

        private DeviceBus bus(MountContext current) {
            return port ? ((Z80Board) current.board()).getPortBus()
                : current.board()
                    .getDeviceBus();
        }

        @Override
        public boolean claimMemoryRange(long address, MemoryMappedDevice device) {
            MountContext current = mounting();
            int size = device.getLength();
            if (size <= 0 || address < 0) return false;
            // Validate before the Z80 board casts a port to int. The board computes the visible window size.
            if (port ? address >= 0xFF : address > (current.z80() ? 0x10000L : 0x100000000L) - size) return false;
            if (!bus(current).addDevice(address, device)) return false;
            devices.add(device);
            current.identity(
                (port ? "port/" : "map/") + address
                    + "/"
                    + size
                    + "/"
                    + device.getClass()
                        .getName());
            return true;
        }

        @Override
        public OptionalLong claimMemoryRange(MemoryMappedDevice device) {
            MountContext current = mounting();
            if (device.getLength() <= 0) return OptionalLong.empty();
            DeviceBus target = bus(current);
            long start = current.z80() ? 0L
                : slot < 0 ? MountContext.BUS_BASE : MountContext.SLOT_BASE + slot * MountContext.SLOT_STRIDE;
            OptionalLong address = target.getAllocationStrategy()
                .findMemoryRange(
                    device,
                    MemoryRangeAllocationStrategy.getMemoryMapIntersectionProvider(target.getMemoryMap()),
                    start);
            return address.isPresent() && claimMemoryRange(address.getAsLong(), device) ? address
                : OptionalLong.empty();
        }
    }

    /** Exposes loads and stores, but requires mapping changes to go through the scoped allocators. */
    static final class GuestMemory implements MemoryMap, AutoCloseable {

        private volatile MemoryMap memory;

        GuestMemory(MemoryMap memory) {
            this.memory = memory;
        }

        private MemoryMap live() {
            MemoryMap map = memory;
            if (map == null) throw new IllegalStateException("VM memory handle expired");
            return map;
        }

        @Override
        public boolean addDevice(long address, MemoryMappedDevice device) {
            throw new UnsupportedOperationException("Use the VM range allocator");
        }

        @Override
        public void removeDevice(MemoryMappedDevice device) {
            throw new UnsupportedOperationException("Mappings are released on unmount");
        }

        @Override
        public Optional<MappedMemoryRange> getMemoryRange(MemoryMappedDevice device) {
            return live().getMemoryRange(device);
        }

        @Override
        public Optional<MappedMemoryRange> getMemoryRange(MemoryRange range) {
            return live().getMemoryRange(range);
        }

        @Override
        public MappedMemoryRange getMemoryRange(long address) {
            return live().getMemoryRange(address);
        }

        @Override
        public long load(long address, int sizeLog2) throws MemoryAccessException {
            return live().load(address, sizeLog2);
        }

        @Override
        public void store(long address, long value, int sizeLog2) throws MemoryAccessException {
            live().store(address, value, sizeLog2);
        }

        @Override
        public void close() {
            memory = null;
        }
    }
}
