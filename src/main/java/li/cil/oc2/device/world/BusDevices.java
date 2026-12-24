/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.world;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.IFluidHandler;

import cofh.api.energy.IEnergyProvider;
import cofh.api.energy.IEnergyReceiver;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModAPIManager;
import li.cil.oc2.Config;
import li.cil.oc2.MachineHost;
import li.cil.oc2.block.ComputerTile;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.energy.EnergyTile;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.rpc.RpcMethod;

/** Read-only bus adapters. Transfers always go through a transposer or robot, never the inspection API. */
public final class BusDevices {

    private static final String RF_API = "CoFHAPI|energy";

    private BusDevices() {}

    static void attach(WorldAccess at, UUID id, String[] aliases, List<RpcDevice> out) {
        if (!at.loaded()) return;
        TileEntity tile = at.tile();
        Binding binding = new Binding(at, at.block(), tile);
        if (tile instanceof ComputerTile computer) {
            if (!at.computerFront(computer)) return;
            out.add(new RpcDevice(id, "item_handler", new Inventory(binding), aliases));
            if (Config.computersUseEnergy() && computer.energyCapacity() > 0) {
                out.add(new RpcDevice(id, "energy_storage", new Power(binding), aliases));
            }
            return;
        }
        if (tile instanceof DeviceTile device) {
            // A drive's block-device mount is directional. Its read-only item handler is accessible on all faces.
            if (device.isDrive()) {
                out.add(new RpcDevice(id, "item_handler", new Inventory(binding), aliases));
            }
            return;
        }
        if (tile instanceof IInventory) {
            out.add(new RpcDevice(id, "item_handler", new Inventory(binding), aliases));
        }
        if (tile instanceof IFluidHandler || binding.block == Blocks.cauldron) {
            out.add(new RpcDevice(id, "fluid_handler", new Tanks(binding), aliases));
        }
        if (tile != null && (ModAPIManager.INSTANCE.hasAPI(RF_API) || Loader.isModLoaded(RF_API))
            && Flux.connects(tile, at.side)) {
            out.add(new RpcDevice(id, "energy_storage", new Power(binding), aliases));
        }
    }

    private record Binding(WorldAccess at, Block block, TileEntity tile) {

        void check() {
            if (!at.loaded() || at.block() != block
                || at.tile() != tile
                || tile instanceof ComputerTile computer && computer != at.host && !at.computerFront(computer)) {
                throw new IllegalStateException("device removed");
            }
        }
    }

    @IODeviceDescription(name = "ITEMS")
    public static final class Inventory {

        private final Supplier<Items.Port> source;

        Inventory(Binding binding) {
            this(() -> {
                binding.check();
                Items.Port port = binding.at.inventory();
                binding.check();
                return port;
            });
        }

        Inventory(Supplier<Items.Port> source) {
            this.source = source;
        }

        static Inventory hardware(MachineHost host, DeviceTile tile) {
            WorldAccess at = new WorldAccess(host, tile.xCoord, tile.yCoord, tile.zCoord, tile.facing());
            Binding binding = new Binding(at, at.block(), tile);
            return new Inventory(() -> {
                binding.check();
                return Items.internal(host.hardware());
            });
        }

        private Items.Port port() {
            return source.get();
        }

        @RpcMethod
        public int getItemSlotCount() {
            return port().size();
        }

        @RpcMethod(parameters = "slot")
        public Map<String, Object> getItemStackInSlot(int slot) {
            return WorldDevices.item(port().peek(slot));
        }

        @RpcMethod(parameters = "slot")
        public int getItemSlotLimit(int slot) {
            return port().limit(slot);
        }

        @IOCallback(1)
        public void getItemSlotCount(IOOutputStream out) throws IOException {
            out.writeU8(Math.min(255, getItemSlotCount()));
        }

        @IOCallback(2)
        public void getItemSlots(IOInputStream args, IOOutputStream out) throws IOException {
            WorldDevices.writeSlots(port(), args, out);
        }

        @IOCallback(3)
        public void getItemSlotLimit(IOInputStream args, IOOutputStream out) throws IOException {
            out.writeU8(Math.min(255, getItemSlotLimit(args.readU8())));
        }
    }

    @IODeviceDescription(name = "FLUIDS")
    public static final class Tanks {

        private final Supplier<Fluids.Port> source;

        Tanks(Binding binding) {
            this(() -> {
                binding.check();
                Fluids.Port port = binding.at.tank();
                binding.check();
                return port;
            });
        }

        Tanks(Supplier<Fluids.Port> source) {
            this.source = source;
        }

        private Fluids.Port port() {
            return source.get();
        }

        @RpcMethod
        public int getFluidTankCount() {
            return port().size();
        }

        @RpcMethod(parameters = "tank")
        public Map<String, Object> getFluidInTank(int tank) {
            return WorldDevices.fluid(port().info(tank).fluid);
        }

        @RpcMethod(parameters = "tank")
        public int getFluidTankCapacity(int tank) {
            return Math.max(0, port().info(tank).capacity);
        }

        @IOCallback(1)
        public void getFluidTankCount(IOOutputStream out) throws IOException {
            out.writeU8(Math.min(255, getFluidTankCount()));
        }

        @IOCallback(2)
        public void getFluidTanks(IOInputStream args, IOOutputStream out) throws IOException {
            WorldDevices.writeTanks(port(), args, out);
        }

        @IOCallback(3)
        public void getFluidTankCapacity(IOInputStream args, IOOutputStream out) throws IOException {
            out.writeU32(getFluidTankCapacity(args.readU8()));
        }
    }

    @IODeviceDescription(name = "ENERGY")
    public static final class Power {

        private final Binding binding;
        private final DeviceTile local;
        private final ItemDevices.Power item;

        Power(MachineHost host, DeviceTile tile) {
            WorldAccess at = new WorldAccess(host, tile.xCoord, tile.yCoord, tile.zCoord, tile.facing());
            this.binding = new Binding(at, at.block(), tile);
            this.local = tile;
            this.item = null;
        }

        private Power(Binding binding) {
            this.binding = binding;
            this.local = binding.tile instanceof ComputerTile computer ? computer : null;
            this.item = null;
        }

        Power(ItemDevices.Power item) {
            this.binding = null;
            this.local = null;
            this.item = item;
        }

        private void check() {
            binding.check();
            if (local == null || local instanceof ComputerTile && local != binding.at.host) {
                binding.at.requireAccess();
                binding.check();
                if (local == null ? !Flux.connects(binding.tile, binding.at.side)
                    : !Config.computersUseEnergy() || local.energyCapacity() <= 0) {
                    throw new IllegalStateException("energy input disconnected");
                }
            }
        }

        @RpcMethod
        public int getEnergyStored() {
            if (item != null) return item.read(false);
            check();
            return Math.max(0, local == null ? Flux.read(binding, false) : local.energy());
        }

        @RpcMethod
        public int getMaxEnergyStored() {
            if (item != null) return item.read(true);
            check();
            return Math.max(0, local == null ? Flux.read(binding, true) : local.energyCapacity());
        }

        @RpcMethod
        public boolean canExtractEnergy() {
            if (item != null) return item.outputs();
            check();
            return local == null ? Flux.outputs(binding.tile) : local.canExtractEnergy();
        }

        @RpcMethod
        public boolean canReceiveEnergy() {
            if (item != null) return item.inputs();
            check();
            return local != null || Flux.inputs(binding.tile);
        }

        @IOCallback(1)
        public void getEnergyStored(IOOutputStream out) throws IOException {
            out.writeU32(getEnergyStored());
        }

        @IOCallback(2)
        public void getMaxEnergyStored(IOOutputStream out) throws IOException {
            out.writeU32(getMaxEnergyStored());
        }

        @IOCallback(3)
        public void canExtractEnergy(IOOutputStream out) throws IOException {
            out.writeU8(canExtractEnergy() ? 1 : 0);
        }

        @IOCallback(4)
        public void canReceiveEnergy(IOOutputStream out) throws IOException {
            out.writeU8(canReceiveEnergy() ? 1 : 0);
        }
    }

    /** Keep optional RF types out of classes loaded on installations without CoFH API. */
    private static final class Flux {

        static boolean connects(TileEntity tile, ForgeDirection side) {
            if (tile instanceof IEnergyReceiver receiver) return receiver.canConnectEnergy(side);
            return tile instanceof IEnergyProvider provider && provider.canConnectEnergy(side);
        }

        static int read(Binding binding, boolean capacity) {
            ForgeDirection side = binding.at.side;
            if (binding.tile instanceof IEnergyReceiver receiver) {
                return capacity ? receiver.getMaxEnergyStored(side) : receiver.getEnergyStored(side);
            }
            IEnergyProvider provider = (IEnergyProvider) binding.tile;
            return capacity ? provider.getMaxEnergyStored(side) : provider.getEnergyStored(side);
        }

        static boolean inputs(TileEntity tile) {
            return tile instanceof IEnergyReceiver;
        }

        static boolean outputs(TileEntity tile) {
            if (tile instanceof EnergyTile energy) return energy.canExtractEnergy();
            return tile instanceof IEnergyProvider;
        }
    }
}
