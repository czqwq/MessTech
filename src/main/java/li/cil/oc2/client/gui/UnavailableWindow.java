/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.gui;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.item.ItemStack;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Sink for the slot packets sent immediately after a server open that the client cannot complete. */
@SideOnly(Side.CLIENT)
final class UnavailableWindow extends Container {

    @Override
    public boolean canInteractWith(EntityPlayer player) {
        return false;
    }

    @Override
    public void putStackInSlot(int index, ItemStack stack) {}

    @Override
    public void putStacksInSlots(ItemStack[] stacks) {}

    boolean mayClose(Container current) {
        // FML sets windowId after initGui. Zero belongs to the player inventory.
        return current == this && windowId != 0;
    }
}
