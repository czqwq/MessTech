/* SPDX-License-Identifier: MIT */

package li.cil.oc2.ethernet;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import li.cil.oc2.Content;

/**
 * Read-only inventory view. The client only chooses a side or the slot of another tunnel device.
 * The server keeps both stacks in place and generates the pair ID itself.
 */
public final class NetworkContainer extends Container {

    public static final int LINK = 6;

    private final EntityPlayer owner;
    private final int heldSlot;
    private ItemStack expected;
    private final boolean nic;

    public NetworkContainer(EntityPlayer player, int slot) {
        owner = player;
        heldSlot = slot;
        expected = ItemStack.copyItemStack(held());
        nic = NetworkDevices.NIC.equals(Content.id(expected));
        for (int i = 0; i < 36; i++) {
            int row = i / 9;
            int y = row == 0 ? 162 : 103 + (row - 1) * 18;
            addSlotToContainer(new Slot(player.inventory, i, 32 + (i % 9) * 18, y) {

                @Override
                public boolean isItemValid(ItemStack stack) {
                    return false;
                }

                @Override
                public boolean canTakeStack(EntityPlayer player) {
                    return false;
                }
            });
        }
    }

    public ItemStack held() {
        return heldSlot < 0 || heldSlot >= 9 ? null : owner.inventory.getStackInSlot(heldSlot);
    }

    public int heldSlot() {
        return heldSlot;
    }

    public boolean isNic() {
        return nic;
    }

    public boolean canLink(int index) {
        if (nic || index < 0 || index >= 36 || index == heldSlot) return false;
        ItemStack other = owner.inventory.getStackInSlot(index);
        return other != null && other != held() && other.stackSize == 1 && NetworkDevices.isTunnel(other);
    }

    public boolean paired(int index) {
        if (!canLink(index) || held() == null) return false;
        UUID id = NetworkDevices.tunnelId(held());
        return id != null && id.equals(NetworkDevices.tunnelId(owner.inventory.getStackInSlot(index)));
    }

    @Override
    public boolean canInteractWith(EntityPlayer player) {
        if (owner != player || !player.isEntityAlive() || player.inventory.currentItem != heldSlot) return false;
        ItemStack stack = held();
        // NetHandlerPlayServer copies the held stack just after opening this window.
        if (stack == null || stack.stackSize != 1
            || (!player.worldObj.isRemote && !ItemStack.areItemStacksEqual(expected, stack))) return false;
        return nic ? NetworkDevices.NIC.equals(Content.id(stack)) : NetworkDevices.isTunnel(stack);
    }

    @Override
    public boolean enchantItem(EntityPlayer player, int id) {
        if (player.worldObj.isRemote || player.openContainer != this || !canInteractWith(player)) return false;
        if (nic && id >= 0 && id < LINK) {
            if (!NetworkDevices.toggle(held(), id)) return false;
        } else if (id >= LINK && canLink(id - LINK)) {
            if (!NetworkDevices.link(held(), owner.inventory.getStackInSlot(id - LINK))) return false;
        } else {
            return false;
        }
        expected = held().copy();
        owner.inventory.markDirty();
        detectAndSendChanges();
        return true;
    }

    @Override
    public ItemStack slotClick(int slotId, int clickedButton, int mode, EntityPlayer player) {
        return null;
    }

    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int slot) {
        return null;
    }
}
