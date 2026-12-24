/* SPDX-License-Identifier: MIT */

package li.cil.oc2.energy;

import java.io.IOException;

import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.Config;
import li.cil.oc2.MachineHost;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.robot.RobotEntity;
import li.cil.oc2.rpc.RpcMethod;

/** Wireless power for the block space immediately above a charger, independent of the device bus. */
@IODeviceDescription(name = "CHARGR")
public final class Charger {

    private static final int POWER_ON_DELAY_TICKS = 5;
    private static final int INVENTORY_PAGE_SIZE = 256;
    private int poweredTicks;
    private boolean charging;
    private boolean transferring;

    void reset() {
        poweredTicks = 0;
        charging = false;
    }

    @RpcMethod
    public boolean isCharging() {
        return charging;
    }

    @IOCallback(1)
    public void isCharging(IOOutputStream results) throws IOException {
        results.writeU8(charging ? 1 : 0);
    }

    boolean transferring() {
        return transferring;
    }

    void tick(DeviceTile source) {
        // A receiver can synchronously pull from us while accepting the wireless offer, before its debit.
        if (transferring) return;
        transferring = true;
        try {
            transfer(source);
        } finally {
            transferring = false;
        }
    }

    private void transfer(DeviceTile source) {
        charging = false;
        if (!Config.chargersUseEnergy() || source.energy() <= 0) {
            poweredTicks = 0;
        } else if (poweredTicks < POWER_ON_DELAY_TICKS) {
            poweredTicks++;
        }

        boolean powered = poweredTicks >= POWER_ON_DELAY_TICKS;
        if (source.active() != powered) source.setActive(powered);
        if (!powered) return;

        World world = source.getWorldObj();
        int x = source.xCoord;
        int y = source.yCoord + 1;
        int z = source.zCoord;
        if (!world.blockExists(x, y, z)) return;
        TileEntity block = world.getTileEntity(x, y, z);
        if (block != null && !block.isInvalid()) charge(source, block);
        if (source.energy() <= 0) return;

        AxisAlignedBB bounds = AxisAlignedBB.getBoundingBox(x, y, z, x + 1, y + 1, z + 1);
        for (Object target : world.getEntitiesWithinAABBExcludingEntity(null, bounds)) {
            if (source.energy() <= 0) break;
            if (target instanceof Entity entity && entity.isEntityAlive()) charge(source, entity);
        }
    }

    private void charge(DeviceTile source, Object target) {
        if (target instanceof DeviceTile tile && "charger".equals(tile.kind())) return;
        if (target instanceof RobotEntity robot && !robot.canAccessCargo()) return;
        // As in OC2, each receiver has its own rate limit, and they share the charger's remaining RF.
        int offered = available(source);
        debit(source, offered, PowerAdapters.receive(target, ForgeDirection.DOWN, offered));
        if (source.energy() <= 0) return;
        if (target instanceof EntityPlayer player) {
            chargeInventory(source, player.inventory);
        } else if (target instanceof MachineHost machine && machine.robot()) {
            chargeInventory(source, machine.robotCargo());
        } else if (target instanceof IInventory inventory) {
            chargeInventory(source, inventory);
        } else if (target instanceof EntityItem drop) {
            ItemStack stack = drop.getEntityItem();
            if (chargeItem(source, stack)) drop.setEntityItemStack(stack);
        }
    }

    private void chargeInventory(DeviceTile source, IInventory inventory) {
        if (inventory == null) return;
        int[] slots = null;
        if (inventory instanceof ISidedInventory sided) {
            slots = sided.getAccessibleSlotsFromSide(ForgeDirection.DOWN.ordinal());
            if (slots == null) return;
        }
        int size = inventory.getSizeInventory();
        int count = slots == null ? size : slots.length;
        if (count <= 0) return;

        // A GTNH storage block may expose millions of slots. Rotate through large inventories in bounded pages.
        long pages = (count + (long) INVENTORY_PAGE_SIZE - 1) / INVENTORY_PAGE_SIZE;
        int first = (int) (Math.floorMod(
            source.getWorldObj()
                .getTotalWorldTime(),
            pages) * INVENTORY_PAGE_SIZE);
        int end = first + Math.min(count - first, INVENTORY_PAGE_SIZE);
        boolean changed = false;
        for (int i = first; i < end && source.energy() > 0; i++) {
            int slot = slots == null ? i : slots[i];
            if (slot < 0 || slot >= size) continue;
            ItemStack stack = inventory.getStackInSlot(slot);
            // Virtual storage displays may return a new stack each time. Updating that copy would silently lose RF.
            if (stack == null || stack.stackSize != 1 || stack != inventory.getStackInSlot(slot)) continue;
            if (chargeItem(source, stack)) changed = true;
        }
        if (changed) inventory.markDirty();
    }

    private boolean chargeItem(DeviceTile source, ItemStack stack) {
        int offered = available(source);
        return debit(source, offered, PowerAdapters.charge(stack, offered));
    }

    private static int available(DeviceTile source) {
        return Math.min(source.energy(), Config.chargerEnergyPerTick);
    }

    private boolean debit(DeviceTile source, int offered, int received) {
        if (received <= 0 || offered <= 0 || !source.consumeEnergy(Math.min(received, offered), false)) return false;
        charging = true;
        return true;
    }
}
