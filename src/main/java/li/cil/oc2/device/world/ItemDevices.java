/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.world;

import java.util.List;

import net.minecraft.entity.Entity;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import cofh.api.energy.IEnergyContainerItem;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModAPIManager;
import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.OC2;
import li.cil.oc2.rpc.RpcDevice;

/**
 * Attach the OC2 query devices for installed items. The hardware slot filter remains authoritative.
 * Reopen item capabilities on snapshots so third-party handlers cannot write into live hardware on inspection.
 */
final class ItemDevices {

    private ItemDevices() {}

    static void attach(MachineHost host, List<RpcDevice> out) {
        if (!(host.world() instanceof WorldServer) || host.world().isRemote) return;
        IInventory hardware = host.hardware();
        for (int slot = Math.max(0, hardware.getSizeInventory() - 4); slot < hardware.getSizeInventory(); ++slot) {
            ItemStack stack = hardware.getStackInSlot(slot);
            // Legacy or removed providers can leave a recoverable item in a slot it may no longer occupy.
            if (Items.empty(stack) || stack.stackSize != 1
                || !Content.id(stack)
                    .isEmpty()
                || !hardware.isItemValidForSlot(slot, stack)) continue;
            Binding binding = new Binding(host, slot, stack);
            String key = host.machineId() + "/hardware/" + slot;
            try {
                if (FluidItems.inspect(binding.copy()) != null) {
                    out.add(RpcDevice.forItem(key, "fluid_handler", new BusDevices.Tanks(binding::tank), stack));
                }
            } catch (RuntimeException | LinkageError error) {
                OC2.LOG.warn("Unable to inspect OC2 hardware fluid container in slot " + slot, error);
            }
            try {
                if ((ModAPIManager.INSTANCE.hasAPI("CoFHAPI|energy") || Loader.isModLoaded("CoFHAPI|energy"))
                    && Flux.supports(stack)) {
                    out.add(RpcDevice.forItem(key, "energy_storage", new BusDevices.Power(new Flux(binding)), stack));
                }
            } catch (RuntimeException | LinkageError error) {
                OC2.LOG.warn("Unable to inspect OC2 hardware RF storage in slot " + slot, error);
            }
            try {
                if (binding.inventory() != null) {
                    out.add(RpcDevice.forItem(key, "item_handler", new BusDevices.Inventory(binding::items), stack));
                }
            } catch (RuntimeException | LinkageError error) {
                OC2.LOG.warn("Unable to inspect OC2 hardware inventory in slot " + slot, error);
            }
        }
    }

    static final class Binding {

        private final MachineHost host;
        private final int slot;
        private final ItemStack stack;
        private final Item item;

        Binding(MachineHost host, int slot, ItemStack stack) {
            this.host = host;
            this.slot = slot;
            this.stack = stack;
            this.item = stack.getItem();
        }

        ItemStack copy() {
            World world = host.world();
            if (!(world instanceof WorldServer) || world.isRemote
                || !world.blockExists(host.x(), host.y(), host.z())
                || host instanceof Entity entity && entity.isDead
                || host instanceof TileEntity tile
                    && (tile.isInvalid() || world.getTileEntity(host.x(), host.y(), host.z()) != tile)
                || stack.stackSize != 1
                || stack.getItem() != item
                || host.hardware()
                    .getStackInSlot(slot) != stack
                || !host.hardware()
                    .isItemValidForSlot(slot, stack)) {
                throw new IllegalStateException("hardware removed");
            }
            return stack.copy();
        }

        private Fluids.Port tank() {
            FluidItems container = FluidItems.inspect(copy());
            if (container == null) throw new IllegalStateException("fluid container removed");
            return container;
        }

        private IInventory inventory() {
            ItemStack snapshot = copy();
            if (Config.allowOCComponents && Loader.isModLoaded("OpenComputers")) {
                IInventory inventory = NativeInventory.open(host, snapshot);
                if (inventory != null && inventory.getInventoryStackLimit() > 0) return inventory;
            }
            return Loader.isModLoaded("gregtech") ? Toolbox.open(snapshot) : null;
        }

        private Items.Port items() {
            IInventory inventory = inventory();
            if (inventory == null) throw new IllegalStateException("item inventory removed");
            return Items.internal(inventory);
        }
    }

    private static final class NativeInventory {

        static IInventory open(MachineHost host, ItemStack stack) {
            WorldAccess at = new WorldAccess(host, host.x(), host.y(), host.z(), host.facing());
            return li.cil.oc.api.Driver.inventoryFor(stack, at.player());
        }
    }

    private static final class Toolbox {

        static IInventory open(ItemStack stack) {
            if (stack.getItem() instanceof gregtech.common.items.ItemGTToolbox) {
                return new gregtech.common.items.toolbox.ToolboxDelegateInventory(stack);
            }
            return null;
        }
    }

    interface Power {

        int read(boolean capacity);

        boolean outputs();

        boolean inputs();
    }

    // Forge 1.7 provides no canReceive / canExtract for items. Simulate on a disposable snapshot.
    private record Flux(Binding binding) implements Power {

        static boolean supports(ItemStack stack) {
            return stack.getItem() instanceof IEnergyContainerItem item && item.getMaxEnergyStored(stack.copy()) > 0;
        }

        @Override
        public int read(boolean capacity) {
            ItemStack stack = binding.copy();
            IEnergyContainerItem item = (IEnergyContainerItem) stack.getItem();
            return Math.max(0, capacity ? item.getMaxEnergyStored(stack) : item.getEnergyStored(stack));
        }

        @Override
        public boolean outputs() {
            ItemStack stack = binding.copy();
            return ((IEnergyContainerItem) stack.getItem()).extractEnergy(stack, 1, true) > 0;
        }

        @Override
        public boolean inputs() {
            ItemStack stack = binding.copy();
            return ((IEnergyContainerItem) stack.getItem()).receiveEnergy(stack, 1, true) > 0;
        }
    }
}
