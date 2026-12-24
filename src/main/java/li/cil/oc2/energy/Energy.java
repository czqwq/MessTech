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

    public static final String RF_API = "CoFHAPI|energy";

    /** Server rates are fixed at startup. Client tooltips receive a separate snapshot without changing the VM. */
    public record ItemCosts(boolean enabled, int riscv, int z80, double memory, double drive, int redstone, int serial,
        int network, int tunnel, int file, int sound, int block) {

        public static ItemCosts current() {
            return new ItemCosts(
                Config.useEnergy,
                Config.riscvCpuEnergyPerTick,
                Config.z80CpuEnergyPerTick,
                Config.memoryEnergyPerMegabytePerTick,
                Config.hardDriveEnergyPerMegabytePerTick,
                Config.redstoneInterfaceCardEnergyPerTick,
                Config.serialInterfaceCardEnergyPerTick,
                Config.networkInterfaceEnergyPerTick,
                Config.networkTunnelEnergyPerTick,
                Config.fileImportExportCardEnergyPerTick,
                Config.soundCardEnergyPerTick,
                Config.blockOperationsModuleEnergyPerTick);
        }
    }

    private static ItemCosts serverCosts = ItemCosts.current();

    private Energy() {}

    public static void initialize() {
        serverCosts = ItemCosts.current();
        PowerAdapters.initialize();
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
        String kind = Content.id(stack);
        boolean cpu = kind.startsWith("cpu_");
        int nominal = "cpu_z80".equals(kind) ? Config.z80CycleBudgetPerSecond : Config.riscvCycleBudgetPerSecond;
        int capacity = kind.startsWith("memory_") || kind.startsWith("hard_drive_") || "floppy".equals(kind)
            ? Content.capacity(stack)
            : 0;
        return costFor(kind, serverCosts, capacity, cpu ? VirtualMachine.frequency(stack) : 0, nominal);
    }

    public static int itemCost(ItemStack stack, ItemCosts costs, int capacity, int frequency, int baseFrequency) {
        return costFor(Content.id(stack), costs, capacity, frequency, baseFrequency);
    }

    static int costFor(String kind, ItemCosts costs, int capacity, int frequency, int baseFrequency) {
        if (!costs.enabled) return 0;
        int cost = switch (kind) {
            case "cpu_riscv", "cpu_creative" -> EnergyMath.cpu(costs.riscv, frequency, baseFrequency);
            case "cpu_z80" -> EnergyMath.cpu(costs.z80, frequency, baseFrequency);
            case "memory_small", "memory_medium", "memory_large" -> EnergyMath.storage(capacity, costs.memory);
            case "hard_drive_small", "hard_drive_medium", "hard_drive_large", "floppy" -> EnergyMath
                .storage(capacity, costs.drive);
            case "redstone_interface_card" -> costs.redstone;
            case "serial_interface_card" -> costs.serial;
            case "network_interface_card" -> costs.network;
            case "network_tunnel_card", "network_tunnel_module" -> costs.tunnel;
            case "file_import_export_card" -> costs.file;
            case "sound_card" -> costs.sound;
            case "block_operations_module" -> costs.block;
            default -> 0;
        };
        return Math.max(0, cost);
    }

    static boolean inputEnabled(EnergyTile tile) {
        if (!Config.useEnergy || tile.energyCapacity() <= 0) return false;
        if (!(tile instanceof DeviceTile device)) return true;
        // A disabled accessory must not keep pulling power into a buffer it can never use.
        return switch (device.kind()) {
            case "charger" -> Config.chargersUseEnergy();
            case "projector" -> Config.projectorsUseEnergy();
            case "internet_gateway" -> Config.internetGatewaysUseEnergy();
            default -> true;
        };
    }

    public static void addDevices(MachineHost host, DeviceTile tile, List<RpcDevice> out) {
        if ("charger".equals(tile.kind())) {
            EnergyTile power = tile;
            out.add(new RpcDevice(tile.deviceId(), "charger", power.charger()));
        }
        if (inputEnabled(tile)) WorldDevices.addEnergy(host, tile, out);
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
