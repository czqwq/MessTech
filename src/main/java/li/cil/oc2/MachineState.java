/* SPDX-License-Identifier: MIT */

package li.cil.oc2;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import li.cil.oc2.api.API;
import li.cil.oc2.block.ComputerTile;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.bus.DeviceBus;
import li.cil.oc2.device.redstone.RedstoneDevices;
import li.cil.oc2.device.world.WorldDevices;
import li.cil.oc2.energy.Energy;
import li.cil.oc2.filecard.FileCard;
import li.cil.oc2.integration.drivers.DriverTarget;
import li.cil.oc2.net.Packets;
import li.cil.oc2.robot.RobotEntity;
import li.cil.oc2.rpc.ProviderState;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.rpc.SystemDevice;
import li.cil.oc2.serial.SerialDevices;
import li.cil.oc2.sound.SoundCards;
import li.cil.oc2.storage.StorageDevices;
import li.cil.oc2.terminal.Terminal;
import li.cil.oc2.vm.VirtualMachine;

/** Common lifecycle for a computer case and a mobile robot. The physical board is always detached before its bus. */
public final class MachineState {

    private final MachineHost host;
    private final VirtualMachine machine;
    private final HardwareInventory hardware;
    private final DeviceBus bus;
    private final ProviderState providers = new ProviderState();
    private final List<DeviceTile> attached = new ArrayList<>();
    private List<RpcDevice> rpcDevices = Collections.emptyList();
    private UUID id = UUID.randomUUID();
    private UUID owner;
    private Terminal terminal;
    private int energy;
    private int itemEnergy;
    private boolean rebuild = true;
    private boolean disposed;

    public MachineState(MachineHost host) {
        this.host = host;
        hardware = new HardwareInventory(host);
        bus = new DeviceBus(host);
        machine = new VirtualMachine(host);
    }

    public UUID machineId() {
        return id;
    }

    public UUID owner() {
        return owner;
    }

    public void owner(UUID value) {
        owner = value;
    }

    public IInventory hardware() {
        return hardware;
    }

    public boolean hasInactiveHardware() {
        return hardware.hasInactiveHardware();
    }

    public boolean hardwareIdle() {
        return !disposed && !machine.isStarting() && !machine.isRunning();
    }

    public VirtualMachine machine() {
        return machine;
    }

    public Terminal terminal() {
        if (terminal == null) terminal = new Terminal();
        return terminal;
    }

    public int energy() {
        return energy;
    }

    public int energyCapacity() {
        return host.robot() ? Config.robotEnergyStorage : Config.computerEnergyStorage;
    }

    public int energyPerTick() {
        return Energy.cost(host, bus.energyPerTick() + itemEnergy);
    }

    public int receiveEnergy(int amount, boolean simulate) {
        if (!Config.useEnergy || amount <= 0) return 0;
        int taken = Math.min(amount, energyCapacity() - energy);
        if (!simulate && taken > 0) {
            energy += taken;
            host.changed();
        }
        return taken;
    }

    public boolean consumeEnergy(int amount, boolean simulate) {
        if (amount < 0) return false;
        if (!Config.useEnergy || energyCapacity() <= 0 || amount == 0) return true;
        if (energy < amount) return false;
        if (!simulate) {
            energy -= amount;
            host.changed();
        }
        return true;
    }

    public void output(byte[] bytes) {
        terminal().put(bytes);
        byte[] answer = terminal.drainInput();
        if (answer.length > 0) machine.input(answer);
        Packets.output(host, bytes);
    }

    public String busError() {
        return bus.error();
    }

    public boolean busReady() {
        return bus.ready();
    }

    public double busEnergyPerTick() {
        return bus.energyPerTick();
    }

    public List<DeviceTile> peripherals() {
        return bus.peripherals();
    }

    public List<RpcDevice> rpcDevices() {
        return rpcDevices;
    }

    public ProviderState providers() {
        return providers;
    }

    /** Flush the current card objects before the inventory can detach or copy their stacks. */
    public void exportCards() {
        machine.join();
        providers.exportCards();
    }

    public List<DriverTarget> driverTargets() {
        return !host.robot() && bus.error()
            .isEmpty() ? bus.driverTargets() : Collections.emptyList();
    }

    public void tick() {
        // Forge may reactivate a dormant Chunk object without another readFromNBT.
        if (disposed) {
            disposed = false;
            bus.invalidate();
            rebuild = true;
        }
        if (bus.tick()) {
            machine.join();
            detach();
            if (bus.error()
                .isEmpty()) {
                attached.addAll(bus.peripherals());
                attached.addAll(bus.cables());
                for (DeviceTile tile : attached) tile.setController(host);
            } else {
                rpcDevices = Collections.emptyList();
            }
            host.syncOCDevices();
            rebuild = true;
        }
        if (rebuild && bus.error()
            .isEmpty()) {
            rebuild = false;
            machine.join();
            rpcDevices = collectDevices();
            machine.busChanged();
        }
        // While the bus is incomplete the VM fences its previous slice and suspends the guest.
        machine.tick();
    }

    private List<RpcDevice> collectDevices() {
        List<RpcDevice> out = new ArrayList<>();
        out.add(SystemDevice.create(host));
        host.addOCDevices(out);
        if (host instanceof RobotEntity robot) {
            robot.addRobotDevices(out);
        } else if (host instanceof ComputerTile) {
            WorldDevices.addComputerDevices(host, out);
            RedstoneDevices.addDevices(host, out);
            SerialDevices.addDevices(host, out);
            FileCard.addDevices(host, out);
            SoundCards.addDevices(host, out);
        }
        for (DeviceTile tile : bus.peripherals()) {
            int first = out.size();
            switch (tile.kind()) {
                case "disk_drive", "flash_drive" -> StorageDevices.addDevices(host, tile, out);
                case "redstone_interface" -> RedstoneDevices.addDevices(host, tile, out);
                case "transposer" -> WorldDevices.addDevices(host, tile, out);
            }
            Energy.addDevices(host, tile, out);
            bus.applyAliases(tile, out, first);
        }
        WorldDevices.addItemDevices(host, out);
        providers.begin();
        itemEnergy = API.addItemDevices(host, out, providers);
        bus.addExternalDevices(out);
        providers.finish();
        return Collections.unmodifiableList(out);
    }

    private void detach() {
        for (DeviceTile tile : attached) {
            if (tile.controller() == host) tile.setController(null);
        }
        attached.clear();
    }

    public void busChanged() {
        bus.invalidate();
    }

    public void refreshDevices() {
        rebuild = true;
    }

    public void hardwareChanged() {
        rebuild = true;
        host.syncOCDevices();
        if (!host.robot()) RedstoneDevices.hardwareChanged(host);
        host.changed();
    }

    public void dispose() {
        if (disposed) return;
        disposed = true;
        machine.dispose();
        providers.unload();
        detach();
        bus.reset();
        itemEnergy = 0;
        rpcDevices = Collections.emptyList();
    }

    public void write(NBTTagCompound tag) {
        NBTTagCompound vmTag = new NBTTagCompound();
        machine.write(vmTag);
        providers.exportCards();
        providers.write(tag, hardware);
        tag.setTag("VM", vmTag);
        tag.setLong("MachineMost", id.getMostSignificantBits());
        tag.setLong("MachineLeast", id.getLeastSignificantBits());
        if (owner != null) {
            tag.setLong("OwnerMost", owner.getMostSignificantBits());
            tag.setLong("OwnerLeast", owner.getLeastSignificantBits());
        }
        if (terminal != null) terminal.write(tag);
        writePortable(tag);
    }

    public void read(NBTTagCompound tag) {
        // Finish the old VM while the hardware, console and old bus graph are still valid.
        machine.read(tag.getCompoundTag("VM"));
        detach();
        bus.reset();
        itemEnergy = 0;
        rpcDevices = Collections.emptyList();
        if (tag.hasKey("MachineMost")) id = new UUID(tag.getLong("MachineMost"), tag.getLong("MachineLeast"));
        owner = tag.hasKey("OwnerMost") ? new UUID(tag.getLong("OwnerMost"), tag.getLong("OwnerLeast")) : null;
        restoreHardware(tag, true);
        providers.read(tag, hardware);
        terminal = null;
        if (tag.hasKey("oc2Terminal")) terminal().read(tag);
        disposed = false;
        bus.invalidate();
    }

    // Drop previews must not pause a guest. Actual harvest and robot pickup call saveInstalledDevices first.
    public void writePortable(NBTTagCompound tag) {
        hardware.write(tag);
        if (energy > 0) tag.setInteger("Energy", energy);
        else tag.removeTag("Energy");
    }

    public void readPortable(NBTTagCompound tag) {
        restoreHardware(tag, false);
    }

    private void restoreHardware(NBTTagCompound tag, boolean fromWorld) {
        providers.clear();
        hardware.read(tag, fromWorld);
        energy = Math.max(0, Math.min(energyCapacity(), tag.getInteger("Energy")));
        rebuild = true;
    }

    public static ItemStack preconfigured(boolean z80, boolean linux) {
        ItemStack result = Content.stack("computer");
        ItemStack[] parts = new ItemStack[14];
        parts[0] = Content.stack(z80 ? "cpu_z80" : "cpu_riscv");
        parts[9] = Content.imaged("flash_memory", z80 ? "flash/z80" : "flash/riscv");
        if (!z80) {
            parts[1] = Content.stack(linux ? "memory_large" : "memory_small");
            if (linux) parts[2] = Content.stack("memory_large");
            parts[5] = Content
                .imaged(linux ? "hard_drive_large" : "hard_drive_small", linux ? "hdd/sedna" : "hdd/openos2");
            parts[10] = Content.stack("network_interface_card");
        }
        NBTTagCompound tag = new NBTTagCompound();
        HardwareInventory.write(tag, parts);
        tag.setInteger("Energy", Config.computerEnergyStorage);
        tag.setBoolean("Preconfigured", true);
        result.setTagCompound(tag);
        return result;
    }
}
