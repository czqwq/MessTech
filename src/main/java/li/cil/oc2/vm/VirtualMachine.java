/* SPDX-License-Identifier: MIT */

package li.cil.oc2.vm;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.ExecutionException;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.api.bus.device.vm.event.VMInitializationException;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.ethernet.NetworkDevices;
import li.cil.oc2.net.Packets;
import li.cil.oc2.projector.ProjectorDevices;
import li.cil.oc2.serial.SerialDevices;
import li.cil.oc2.sound.SoundCards;
import li.cil.oc2.storage.SnapshotStore;
import li.cil.oc2.storage.StorageDevices;

/**
 * Server-side lifecycle shared by computers and robots. Hardware, disk leases, input/output and world operations
 * are owned by the server thread. Only the finite CPU slices submitted by {@link VmRunner} leave that thread.
 */
public final class VirtualMachine {

    private static final Logger LOG = LogManager.getLogger(VirtualMachine.class);
    private static final String ERROR = "gui.oc2.computer.error.";
    private static final int MOUNT_RETRY_TICKS = 10 * VmRunner.TICKS_PER_SECOND;
    private static final Set<VirtualMachine> ACTIVE = new HashSet<>();

    private final MachineHost host;
    private final Set<DeviceTile> mountedDevices = Collections.newSetFromMap(new IdentityHashMap<>());
    private GuestBoard guest;
    private VmRunner runner;
    private SnapshotStore snapshot;
    private NBTTagCompound reference;
    private String failure = "";
    private long instructions;
    private boolean starting;
    private boolean dirty;
    private boolean busChanged;
    private int retryTicks;
    private long bootRequest;

    public VirtualMachine(MachineHost host) {
        this.host = host;
    }

    /** The NBT tuning knob can underclock a processor, but never override the server's cycle budget. */
    public static int frequency(ItemStack cpu) {
        int maximum;
        switch (Content.id(cpu)) {
            case "cpu_riscv" -> maximum = Config.riscvCycleBudgetPerSecond;
            case "cpu_z80" -> maximum = Config.z80CycleBudgetPerSecond;
            case "cpu_creative" -> maximum = 1_000_000_000;
            default -> {
                return 0;
            }
        }
        maximum = Math.max(VmRunner.TICKS_PER_SECOND, maximum);
        if (!cpu.hasTagCompound() || !cpu.getTagCompound()
            .hasKey("oc2", 10)) return maximum;
        NBTTagCompound data = cpu.getTagCompound()
            .getCompoundTag("oc2");
        if (!data.hasKey("frequency", 3)) return maximum;
        return Math.max(VmRunner.TICKS_PER_SECOND, Math.min(maximum, data.getInteger("frequency")));
    }

    public boolean isRunning() {
        return guest != null && host.busError()
            .isEmpty();
    }

    public boolean isStarting() {
        return starting || guest != null && !host.busError()
            .isEmpty();
    }

    public String error() {
        String bus = host.busError();
        return bus.isEmpty() ? failure : bus;
    }

    /** Completed RISC-V instructions or Z80 T-states, sampled after a worker slice. */
    public long instructions() {
        return instructions;
    }

    public void start() {
        if (guest != null || starting) return;
        // A rejected image survives the failed restore. Only the next explicit cold start, stop or
        // hardware edit can retire it. A temporary lack of resources retries the original image instead.
        if (reference != null && !failure.isEmpty() && !retryable(failure)) release(true);
        failure = "";
        starting = true;
        bootRequest++;
        host.changed();
    }

    public void shutdown() {
        if (guest == null || !guest.requestPower(false)) stop();
        else dirty = true;
    }

    public void reboot() {
        if (guest == null && !starting) return;
        if (guest == null || !guest.requestPower(true)) {
            stop();
            start();
        } else dirty = true;
    }

    public void stop() {
        boolean running = guest != null;
        join();
        if (running && guest == null) return; // A worker failure has already powered off the machine.
        powerOff("");
    }

    /** A removed case or replaced hardware cannot resume this guest on a later chunk load. */
    public void discardState() {
        if (guest != null || starting || reference != null) stop();
    }

    public void busChanged() {
        busChanged = true;
    }

    /** A disk can change after a save but before the next CPU slice, including in another chunk. */
    public void mediaChanged(DeviceTile tile) {
        if (mountedDevices.contains(tile)) {
            dirty = true;
            host.changed();
        }
    }

    /**
     * The remote chunk may be saved or revived independently. Save its controller while the original disk,
     * framebuffer or keyboard is still mapped, then release all references to the old tile objects.
     */
    public void peripheralUnloaded(DeviceTile tile) {
        if (mountedDevices.contains(tile)) suspend();
    }

    private void suspend() {
        dispose();
        host.changed();
    }

    private static boolean mapped(DeviceTile device, boolean z80) {
        return switch (device.kind()) {
            case "disk_drive", "flash_drive" -> true;
            case "projector", "keyboard" -> !z80;
            default -> false;
        };
    }

    private boolean unchangedHardware() {
        int count = 0;
        for (DeviceTile device : host.peripherals()) {
            if (!mapped(device, guest.context.z80())) continue;
            if (!mountedDevices.contains(device)) return false;
            count++;
        }
        return mountedDevices.size() == count && guest.context.extensions.unchanged(host.rpcDevices());
    }

    public void input(byte[] bytes) {
        if (isRunning() && bytes != null && bytes.length > 0) {
            guest.input(bytes);
            dirty = true;
        }
    }

    public void tick() {
        if (!starting && guest == null) return;
        try {
            if (!host.busError()
                .isEmpty()) {
                // Incomplete or ambiguous networks must not execute even queued RPC operations.
                // A scan can detect an unloaded chunk before Forge invokes the tile unload hooks.
                // Release mapped devices in that case as well. A new TE with the same stable ID is safe
                // to restore, while a different disk or device still fails the boot-time identity check.
                if (!mountedDevices.isEmpty() || guest != null && guest.context.extensions.hasDevices()) suspend();
                else join();
                return;
            }
            if (starting) {
                if (retryTicks > 0 && --retryTicks > 0) return;
                mount();
                return;
            }
            if (runner.busy()) return;
            finishSlice(false);
            GuestBoard current = guest;
            if (current == null) return;
            if (guest.restarting()) {
                powerOff("");
                start();
                return;
            }
            if (!guest.running()) {
                powerOff(guest.halted() ? ERROR + "halted" : "");
                return;
            }
            // RPC devices can be rebuilt in place. MMIO and port addresses are fixed in the boot device tree.
            boolean unchanged = current.context.extensions.present() && (!busChanged || unchangedHardware());
            // A Forge access check may synchronously break the computer or remove a card.
            if (guest != current) return;
            if (!unchanged) {
                powerOff(ERROR + "hardware_changed");
                return;
            }
            if (!host.consumeEnergy(host.energyPerTick(), false)) {
                powerOff(ERROR + "not_enough_energy");
                return;
            }
            boolean refresh = busChanged;
            busChanged = false;
            dirty = true;
            guest.tick(
                host.world()
                    .getTotalWorldTime(),
                refresh);
            // A callback may have stopped the machine or invalidated its bus.
            if (guest == current && isRunning() && !busChanged && current.context.extensions.present()) {
                runner.submit();
            }
        } catch (MountContext.Failure e) {
            powerOff(e.getMessage());
        } catch (IOException e) {
            LOG.error("Failed to access OC2 machine storage", e);
            powerOff(ERROR + "storage_corrupted");
        } catch (RuntimeException | LinkageError e) {
            LOG.error("Failed to run OC2 machine", e);
            powerOff(ERROR + "unknown");
        }
    }

    private void mount() throws IOException {
        long request = bootRequest;
        IInventory hardware = host.hardware();
        ItemStack cpu = hardware.getStackInSlot(0);
        int frequency = frequency(cpu);
        if (frequency == 0) throw new MountContext.Failure("missing_cpu");
        if (!host.consumeEnergy(host.energyPerTick(), true)) throw new MountContext.Failure("not_enough_energy");
        boolean z80 = "cpu_z80".equals(Content.id(cpu));
        GuestBoard next = new GuestBoard(host, z80, frequency);
        boolean mounted = false;
        try {
            for (int i = 0; i < hardware.getSizeInventory(); i++) {
                ItemStack stack = hardware.getStackInSlot(i);
                String id = Content.id(stack);
                next.context.identity(i + "/" + id);
                if (!z80 && id.startsWith("memory_")) next.addMemory(Content.capacity(stack));
            }
            // The Z80 module carries its own 64 KiB, which already fill its entire address space.
            if (z80) next.addMemory(64 * 1024);
            next.mountBuiltins();
            for (DeviceTile device : host.peripherals()) {
                if (mapped(device, z80)) mountedDevices.add(device);
            }
            StorageDevices.mount(next.context, reference != null);
            SerialDevices.mount(next.context);
            if (!z80) {
                NetworkDevices.mount(next.context);
                ProjectorDevices.mount(next.context);
                SoundCards.mount(next.context);
            }
            next.context.extensions.mount(host.rpcDevices());
            // A mount callback can stop, restart, or unload the host. A stale attempt must never publish its board.
            if (!starting || request != bootRequest
                || !host.busError()
                    .isEmpty())
                return;
            if (!next.context.extensions.present()) throw new MountContext.Failure("hardware_changed");
            if (reference != null) {
                restore(next);
            } else {
                next.boot();
                host.terminal()
                    .reset();
                Packets.refresh(host);
            }
            guest = next;
            runner = new VmRunner(guest);
            instructions = guest.instructions();
            busChanged = false;
            dirty = true;
            starting = false;
            retryTicks = 0;
            failure = "";
            ACTIVE.add(this);
            mounted = true;
        } catch (MountContext.Retry e) {
            // Only retry an active mount request. The finally block releases the whole partial boot, including
            // any earlier disk leases and RAM, while preserving the original snapshot reference.
            if (!starting || request != bootRequest) return;
            retryTicks = MOUNT_RETRY_TICKS;
            failure = e.getMessage();
        } finally {
            if (!mounted) {
                mountedDevices.clear();
                next.close();
            }
        }
        host.changed();
    }

    private void restore(GuestBoard next) throws IOException {
        SnapshotStore store = null;
        try {
            store = SnapshotStore.open(host.world(), reference);
            store.read(next::read);
            snapshot = store;
        } catch (IOException | RuntimeException | LinkageError e) {
            // A failed validation must never grant the right to delete a different machine's snapshot.
            if (store != null) store.close();
            if (e instanceof MountContext.Failure mount && retryable(mount.getMessage())) throw mount;
            LOG.warn("Cannot restore OC2 machine state, leaving the machine powered off", e);
            throw new MountContext.Failure("state_lost");
        }
    }

    /** Synchronously fence a pending slice before an inventory change, save or detach. */
    public void join() {
        finishSlice(true);
    }

    private void finishSlice(boolean pause) {
        if (runner == null) return;
        GuestBoard current = guest;
        try {
            runner.join();
            if (pause) current.context.extensions.pause();
            if (guest != current) return;
            instructions = guest.instructions();
            byte[] output = guest.drain();
            if (output.length > 0) host.output(output);
        } catch (ExecutionException | VMInitializationException e) {
            if (guest != current) return;
            Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
            LOG.error("OC2 CPU or VM device failed", cause);
            powerOff(
                ERROR + (cause instanceof VMInitializationException failed ? VMDevices.code(
                    failed.getErrorMessage()
                        .orElse(null),
                    "vm_device_failed") : "unknown"));
        }
    }

    private void powerOff(String cause) {
        // Mount failures leave the original image untouched until the user can inspect the error.
        boolean keepPaused = starting && guest == null && reference != null && !cause.isEmpty();
        starting = false;
        retryTicks = 0;
        failure = cause;
        release(!keepPaused);
        host.onOCShutdown();
        host.changed();
    }

    /** Whether a later manual start should reuse the snapshot. Only MountContext.Retry schedules an automatic start. */
    private static boolean retryable(String error) {
        return (ERROR + "insufficient_memory").equals(error) || (ERROR + "not_enough_energy").equals(error)
            || (ERROR + "storage_full").equals(error)
            || (ERROR + "storage_inconsistent").equals(error);
    }

    private void release(boolean discard) {
        ACTIVE.remove(this);
        mountedDevices.clear();
        GuestBoard previous = guest;
        VmRunner previousRunner = runner;
        guest = null;
        runner = null;
        if (previousRunner != null) {
            try {
                previousRunner.join();
            } catch (ExecutionException e) {
                LOG.error("OC2 CPU worker failed during shutdown", e.getCause());
            }
        }
        if (previous != null) {
            try {
                previous.context.extensions.pause();
            } catch (RuntimeException | LinkageError e) {
                LOG.error("OC2 VM device could not pause during shutdown", e);
            } finally {
                previous.close();
            }
        }
        if (snapshot != null) {
            try {
                if (discard) snapshot.delete();
                else snapshot.close();
            } catch (IOException e) {
                LOG.warn("Cannot delete the obsolete OC2 snapshot", e);
            }
            snapshot = null;
        } else if (discard && reference != null) {
            // No lease is held between a peripheral unload and its return. A stop or hardware change in
            // this interval must not leak a quota slot, or trust an arbitrary reference from a save file.
            try (SnapshotStore paused = SnapshotStore.open(host.world(), reference)) {
                paused.read(in -> GuestBoard.verifyOwner(in, host.machineId()));
                paused.delete();
            } catch (IOException | RuntimeException e) {
                if (!failure.equals(ERROR + "state_lost")) LOG.warn("Cannot retire a suspended OC2 snapshot", e);
            }
        }
        if (discard) reference = null;
        dirty = false;
    }

    /**
     * Server-thread preflight before breaking a computer or collecting a robot. Flush the live media while
     * the machine can still be kept in place on failure. Leave shutdown and snapshot retirement to the caller.
     */
    public boolean prepareRemoval() {
        join();
        GuestBoard current = guest;
        if (current == null) return true;
        try {
            current.context.save();
            return true;
        } catch (IOException | RuntimeException | LinkageError error) {
            LOG.error("Cannot save OC2 media before removal", error);
            dirty = true;
            host.changed();
            return false;
        }
    }

    private void checkpoint() {
        join();
        if (guest == null || !dirty && !guest.context.extensions.hasDevices()) return;
        try {
            guest.context.save();
            if (snapshot == null) snapshot = SnapshotStore.open(host.world(), null);
            snapshot.write(guest::write);
            reference = snapshot.reference();
            dirty = false;
            failure = "";
        } catch (IOException | RuntimeException | LinkageError e) {
            // The store replaces an existing complete image only after the new image was written in full.
            // Keep the machine alive and retry on the next save. Do not resume outdated registers against newer disks.
            LOG.error("Cannot save OC2 machine state", e);
            reference = null;
            failure = e instanceof MountContext.Failure ? e.getMessage() : ERROR + "state_lost";
        }
    }

    /** Only the snapshot reference belongs in a world save. Never call this for a client update packet. */
    public void write(NBTTagCompound tag) {
        checkpoint();
        tag.setBoolean("powered", starting || guest != null && reference != null);
        tag.setString("error", failure);
        if (starting && retryTicks > 0) tag.setInteger("retryTicks", retryTicks);
        else tag.removeTag("retryTicks");
        if (reference != null) tag.setTag("snapshot", reference.copy());
        else tag.removeTag("snapshot");
    }

    public void read(NBTTagCompound tag) {
        bootRequest++;
        if (guest != null) {
            join();
            release(false);
        }
        starting = tag.getBoolean("powered");
        String error = tag.getString("error");
        failure = error.startsWith(ERROR) && error.length() < 96 ? error : "";
        boolean hasImage = (starting || !failure.isEmpty()) && tag.hasKey("snapshot");
        reference = hasImage && tag.hasKey("snapshot", 10) ? (NBTTagCompound) tag.getCompoundTag("snapshot")
            .copy() : null;
        instructions = 0;
        if (hasImage && !SnapshotStore.validReference(reference)) {
            starting = false;
            reference = null;
            failure = ERROR + "state_lost";
        }
        retryTicks = starting && !failure.isEmpty() && tag.hasKey("retryTicks", 3)
            ? Math.max(0, Math.min(MOUNT_RETRY_TICKS, tag.getInteger("retryTicks")))
            : 0;
    }

    /** Unload can precede NBT serialization and Forge may later reuse a dormant chunk object. */
    public void dispose() {
        bootRequest++;
        if (guest == null) return;
        checkpoint();
        starting = reference != null;
        release(false);
    }

    public static void unload(World world) {
        for (VirtualMachine vm : new ArrayList<>(ACTIVE)) {
            if (vm.host.world() == world) vm.dispose();
        }
    }

    public static void shutdownWorkers() {
        for (VirtualMachine vm : new ArrayList<>(ACTIVE)) vm.dispose();
        VmRunner.shutdown();
    }
}
