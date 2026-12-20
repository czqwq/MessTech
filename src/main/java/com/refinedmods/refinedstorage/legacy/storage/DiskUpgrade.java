package com.refinedmods.refinedstorage.legacy.storage;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

/**
 * Legacy equivalent of StorageContainerUpgradeRecipe. Vanilla 1.7.10 recipes cannot return a different part for
 * each input slot. Exchange the parts once on the server instead, outside recipe previews and autocrafting.
 */
final class DiskUpgrade {

    private DiskUpgrade() {}

    static boolean inDrive(RSNode node, EntityPlayer player, ItemStack held, DiskMount mount) {
        if (!node.is("disk_drive") || !player.isSneaking()
            || !RSContent.id(held)
                .endsWith("_storage_part")) {
            return false;
        }
        if (player.worldObj.isRemote || player.getCurrentEquippedItem() != held || held.stackSize < 1) return true;
        if (!node.allows(player, Permission.CONFIGURE) || !node.allows(player, Permission.INSERT)
            || !node.allows(player, Permission.EXTRACT)
            || !node.allows(player, Permission.OPEN)) return true;
        int selected = -1;
        for (int i = 0; i < node.slots(); i++) {
            ItemStack medium = node.getStackInSlot(i);
            if (medium == null || !canUpgrade(RSContent.id(medium), RSContent.id(held))) continue;
            if (selected >= 0) {
                player.addChatMessage(new ChatComponentTranslation("refinedstorage.storage.ambiguous"));
                return true;
            }
            selected = i;
        }
        if (selected < 0) {
            player.addChatMessage(new ChatComponentTranslation("refinedstorage.storage.incompatible"));
            return true;
        }
        ItemStack oldPart = exchange(player, node, selected, mount, held);
        if (oldPart != null) {
            if (held.stackSize == 0) player.inventory.setInventorySlotContents(player.inventory.currentItem, oldPart);
            else give(player, oldPart);
            player.addChatMessage(new ChatComponentTranslation("refinedstorage.storage.upgraded_drive", selected + 1));
        }
        return true;
    }

    static ItemStack inHotbar(EntityPlayer player, ItemStack held) {
        if (!player.isSneaking() || player.worldObj.isRemote
            || held == null
            || held.stackSize < 1
            || player.getCurrentEquippedItem() != held) return held;
        int next = (player.inventory.currentItem + 1) % InventoryPlayer.getHotbarSize();
        ItemStack target = player.inventory.getStackInSlot(next);
        if (!canUpgrade(RSContent.id(target), RSContent.id(held))) return held;
        ItemStack oldPart = exchange(player, null, next, null, held);
        if (oldPart == null) return held;
        player.addChatMessage(new ChatComponentTranslation("refinedstorage.storage.upgraded_held", next + 1));
        if (held.stackSize == 0) return oldPart;
        give(player, oldPart);
        return held;
    }

    static boolean canUpgrade(String kind, String part) {
        return (RSContent.isDisk(kind) || RSContent.isStorageBlock(kind)) && part.endsWith("_storage_part")
            && RSStorage.isFluid(kind) == RSStorage.isFluid(part)
            && RSStorage.capacity(kind) > 0
            && RSStorage.capacity(part) > RSStorage.capacity(kind);
    }

    private static ItemStack exchange(EntityPlayer player, RSNode drive, int slot, DiskMount mount, ItemStack part) {
        ItemStack medium = drive == null ? player.inventory.getStackInSlot(slot) : drive.getStackInSlot(slot);
        String current = RSContent.id(medium);
        String component = RSContent.id(part);
        if (medium == null || medium.stackSize != 1 || !canUpgrade(current, component)) return null;
        boolean disk = RSContent.isDisk(current);
        String newKind = component.substring(0, component.length() - "part".length()) + (disk ? "disk" : "block");
        ItemStack replacement = RSContent.stack(newKind, 1);
        ItemStack refund = RSContent.stack(current.substring(0, current.lastIndexOf('_') + 1) + "part", 1);
        if (drive != null && !drive.isItemValidForSlot(slot, replacement)) return null;
        if (medium.hasTagCompound()) replacement.setTagCompound(
            (NBTTagCompound) medium.getTagCompound()
                .copy());
        if (!RSStorage.empty(medium)) {
            RSStorageData data = RSStorageData.get(player.worldObj);
            StorageDisk contents = data == null ? null : data.resolve(medium.getTagCompound(), current);
            if (contents == null || (contents.inUse() && (mount == null || !mount.owns(slot, contents)))
                || !contents.expand(newKind)) {
                player.addChatMessage(new ChatComponentTranslation("refinedstorage.storage.unavailable"));
                return null;
            }
            replacement.getTagCompound()
                .setLong(RSStorageData.USED, contents.getStored());
        }
        if (drive == null) player.inventory.setInventorySlotContents(slot, replacement);
        else drive.setInventorySlotContents(slot, replacement);
        if (!player.capabilities.isCreativeMode) part.stackSize--;
        player.inventory.markDirty();
        return refund;
    }

    private static void give(EntityPlayer player, ItemStack part) {
        if (!player.inventory.addItemStackToInventory(part)) player.dropPlayerItemWithRandomChoice(part, false);
    }
}
