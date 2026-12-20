/* SPDX-License-Identifier: MIT */

package li.cil.oc2.serial;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

/** Only the held card can be configured. Its read-only slot synchronizes the server's NBT back to the client. */
public final class SerialContainer extends Container {

    public static final int ADDRESS_HIGH = 16;
    public static final int ADDRESS_LOW = 32;

    private final EntityPlayer owner;
    private final int hotbar;
    private ItemStack expected;
    private int addressHigh = -1;

    public SerialContainer(EntityPlayer player, int slot) {
        owner = player;
        hotbar = slot;
        expected = held() != null ? held().copy() : null;
        if (hotbar >= 0 && hotbar < 9) {
            addSlotToContainer(new Slot(player.inventory, hotbar, 10, 9) {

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

    private ItemStack held() {
        return hotbar >= 0 && hotbar < 9 ? owner.inventory.getStackInSlot(hotbar) : null;
    }

    public int address() {
        return SerialDevices.address(held());
    }

    public int sideMask() {
        return SerialDevices.sideMask(held());
    }

    @Override
    public boolean canInteractWith(EntityPlayer player) {
        ItemStack stack = held();
        return player == owner && player.isEntityAlive() && owner.inventory.currentItem == hotbar
        // NetHandlerPlayServer copies the selected stack when processing the opening right-click.
            && (player.worldObj.isRemote || ItemStack.areItemStacksEqual(stack, expected))
            && stack != null
            && stack.stackSize == 1
            && SerialDevices.isCard(stack);
    }

    @Override
    public boolean enchantItem(EntityPlayer player, int command) {
        if (player.worldObj.isRemote || player.openContainer != this || !canInteractWith(player)) return false;
        // C11PacketEnchantItem carries one signed byte. Stage the high nibble without mutating the stack.
        int previous = addressHigh;
        addressHigh = -1;
        if (command >= 0 && command < 6) {
            if (!SerialDevices.toggle(held(), command)) return false;
        } else if (command >= ADDRESS_HIGH && command < ADDRESS_HIGH + 16) {
            addressHigh = (command - ADDRESS_HIGH) << 4;
            return true;
        } else if (previous >= 0 && command >= ADDRESS_LOW && command < ADDRESS_LOW + 16) {
            int address = previous | (command - ADDRESS_LOW);
            if (!SerialDevices.setAddress(held(), address)) return false;
        } else {
            return false;
        }
        expected = held().copy();
        player.inventory.markDirty();
        detectAndSendChanges();
        return true;
    }

    @Override
    public ItemStack slotClick(int slot, int button, int mode, EntityPlayer player) {
        return null;
    }

    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        return null;
    }
}
