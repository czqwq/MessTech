/* SPDX-License-Identifier: MIT */

package li.cil.oc2.energy;

import java.util.List;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.device.world.WorldDevices;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.vm.VirtualMachine;

/** OC2's CPU and device bus draw, in RF per tick. The charger and projector have separate buffers. */
public final class Energy {

    private Energy() {}

    public static void initialize() {
        if (PowerAdapters.HAS_OC) OpenComputersPower.initialize();
    }

    public static int cost(MachineHost host) {
        return cost(host, host.busEnergyPerTick());
    }

    public static int cost(MachineHost host, double busEnergy) {
        if (!Config.useEnergy || host.energyCapacity() <= 0) return 0;
        IInventory hardware = host.hardware();
        ItemStack processor = hardware.getStackInSlot(0);
        int cpu = itemCost(processor);
        if (host.robot()) cpu = EnergyMath.round(cpu * Config.robotCpuEnergyMultiplier);
        boolean z80 = "cpu_z80".equals(Content.id(processor));
        double total = cpu + (busEnergy > 0 ? busEnergy : 0);
        for (int slot = 1; slot < hardware.getSizeInventory(); slot++) {
            ItemStack stack = hardware.getStackInSlot(slot);
            // The upstream sound device provider only attaches to RISC-V boards.
            if (z80 && "sound_card".equals(Content.id(stack))) continue;
            total += itemCost(stack);
        }
        return EnergyMath.total(total);
    }

    public static int itemCost(ItemStack stack) {
        if (stack == null || !Config.useEnergy) return 0;
        int cost = switch (Content.id(stack)) {
            case "cpu_riscv", "cpu_creative" -> EnergyMath
                .cpu(Config.riscvCpuEnergyPerTick, VirtualMachine.frequency(stack), Config.riscvCycleBudgetPerSecond);
            case "cpu_z80" -> EnergyMath
                .cpu(Config.z80CpuEnergyPerTick, VirtualMachine.frequency(stack), Config.z80CycleBudgetPerSecond);
            case "memory_small", "memory_medium", "memory_large" -> EnergyMath
                .storage(Content.capacity(stack), Config.memoryEnergyPerMegabytePerTick);
            case "hard_drive_small", "hard_drive_medium", "hard_drive_large", "floppy" -> EnergyMath
                .storage(Content.capacity(stack), Config.hardDriveEnergyPerMegabytePerTick);
            case "redstone_interface_card" -> Config.redstoneInterfaceCardEnergyPerTick;
            case "serial_interface_card" -> Config.serialInterfaceCardEnergyPerTick;
            case "network_interface_card" -> Config.networkInterfaceEnergyPerTick;
            case "network_tunnel_card", "network_tunnel_module" -> Config.networkTunnelEnergyPerTick;
            case "file_import_export_card" -> Config.fileImportExportCardEnergyPerTick;
            case "sound_card" -> Config.soundCardEnergyPerTick;
            case "block_operations_module" -> Config.blockOperationsModuleEnergyPerTick;
            default -> 0;
        };
        return Math.max(0, cost);
    }

    public static void addDevices(MachineHost host, DeviceTile tile, List<RpcDevice> out) {
        if ("charger".equals(tile.kind())) {
            EnergyTile power = tile;
            out.add(new RpcDevice(tile.deviceId(), "charger", power.charger()));
        }
        if (Config.useEnergy && tile.energyCapacity() > 0) WorldDevices.addEnergy(host, tile, out);
    }

    public static void tick(DeviceTile tile) {
        World world = tile.getWorldObj();
        if (world == null || world.isRemote || tile.isInvalid()) return;
        if ("charger".equals(tile.kind())) {
            EnergyTile power = tile;
            power.charger()
                .tick(tile);
        } else if ("creative_energy".equals(tile.kind())) {
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                int x = tile.xCoord + side.offsetX;
                int y = tile.yCoord + side.offsetY;
                int z = tile.zCoord + side.offsetZ;
                if (!world.blockExists(x, y, z)) continue;
                TileEntity target = world.getTileEntity(x, y, z);
                if (target != null && !target.isInvalid()) {
                    PowerAdapters.receive(target, side.getOpposite(), Integer.MAX_VALUE);
                }
            }
        }
    }
}
