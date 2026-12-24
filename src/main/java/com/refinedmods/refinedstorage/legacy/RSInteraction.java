package com.refinedmods.refinedstorage.legacy;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;

import com.refinedmods.refinedstorage.legacy.recipe.RecoloringRecipe;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

import gregtech.api.GregTechAPI;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTUtility;

public final class RSInteraction {

    private RSInteraction() {}

    public static boolean use(RSNode node, EntityPlayer player, ItemStack held, int side) {
        if (held == null) return false;
        String id = RSContent.id(held);
        int dyeColor = player.isSneaking() && RSContent.colorable(node.id) ? RecoloringRecipe.dyeColor(held) : -1;
        boolean dye = dyeColor >= 0;
        boolean gtWrench = !dye && id.isEmpty() && GTUtility.isStackInList(held, GregTechAPI.sWrenchList);
        boolean wrench = id.equals("wrench") || gtWrench;
        boolean card = id.equals("configuration_card");
        boolean debug = id.equals("debug_stick") && player.capabilities.isCreativeMode;
        if (!dye && !wrench && !card && !debug) return false;
        World world = node.getWorldObj();
        if (world.isRemote) return true;
        if (debug) {
            player.addChatMessage(
                new ChatComponentTranslation(
                    "refinedstorage.tool.status",
                    node.id,
                    node.network == null ? 0
                        : node.network.nodes()
                            .size(),
                    node.network == null ? 0 : node.network.usage()));
            return true;
        }
        if (!player.canPlayerEdit(node.xCoord, node.yCoord, node.zCoord, side, held)
            || !node.allows(player, card ? Permission.CONFIGURE : Permission.BUILD)
            || ((node.is("security_manager") || node.is("relay")) && !node.allows(player, Permission.SECURITY))) {
            player.addChatMessage(new ChatComponentTranslation("refinedstorage.security.denied"));
            return true;
        }
        if (card) {
            configure(node, player, held);
        } else if (wrench && player.isSneaking()) {
            if (!(player instanceof EntityPlayerMP mp)
                || !world.canMineBlock(player, node.xCoord, node.yCoord, node.zCoord)
                || ForgeHooks
                    .onBlockBreakEvent(
                        world,
                        mp.theItemInWorldManager.getGameType(),
                        mp,
                        node.xCoord,
                        node.yCoord,
                        node.zCoord)
                    .isCanceled()
                || RSNode.at(world, node.xCoord, node.yCoord, node.zCoord) != node) return true;
            if (gtWrench && !payWrench(player, held)) return true;
            node.wrenched = true;
            try {
                world.setBlockToAir(node.xCoord, node.yCoord, node.zCoord);
            } finally {
                node.wrenched = false;
            }
        } else {
            int oldColor = node.color;
            int oldFacing = node.facing;
            int oldRoll = node.roll;
            if (dye) {
                node.color = dyeColor;
                if (oldColor == node.color) return true;
            } else {
                ForgeDirection axis = ForgeDirection.getOrientation(side);
                if (axis == ForgeDirection.UNKNOWN) return true;
                ForgeDirection next = node.direction()
                    .getRotation(axis);
                if (next == node.direction()) {
                    if (side < 2 && !RSContent.isCableLike(node.id) && !node.is("autocrafter"))
                        node.roll = (node.roll + 1) & 3;
                    else next = side < 2 ? ForgeDirection.NORTH : ForgeDirection.UP;
                }
                node.facing = next.ordinal();
            }
            boolean allowed = RSAccess.canConnect(node, player);
            if (!allowed || gtWrench && !payWrench(player, held)) {
                node.color = oldColor;
                node.facing = oldFacing;
                node.roll = oldRoll;
                if (!allowed) player.addChatMessage(new ChatComponentTranslation("refinedstorage.security.denied"));
                return true;
            }
            if (dye && !player.capabilities.isCreativeMode)
                player.inventory.decrStackSize(player.inventory.currentItem, 1);
            node.changed();
        }
        if (wrench)
            world.playSoundEffect(node.xCoord + .5, node.yCoord + .5, node.zCoord + .5, "refinedstorage:wrench", 1, 1);
        return true;
    }

    private static boolean payWrench(EntityPlayer player, ItemStack held) {
        if (player.capabilities.isCreativeMode) return true;
        if (!GTModHandler.damageOrDechargeItem(held, 1, 1000, player)) return false;
        if (held.stackSize <= 0) ForgeEventFactory.onPlayerDestroyItem(player, held);
        return true;
    }

    static void keepSettings(RSNode node, ItemStack drop) {
        NBTTagCompound settings = new NBTTagCompound();
        node.writeConfig(settings);
        NBTTagCompound tag = drop.hasTagCompound() ? (NBTTagCompound) drop.getTagCompound()
            .copy() : new NBTTagCompound();
        tag.setTag("Settings", settings);
        if (RSNodeData.fitsItemPacket(tag)) drop.setTagCompound(tag);
    }

    private static void configure(RSNode node, EntityPlayer player, ItemStack card) {
        NBTTagCompound tag = card.hasTagCompound() ? (NBTTagCompound) card.getTagCompound()
            .copy() : new NBTTagCompound();
        if (!tag.hasKey("Config", 10)) {
            NBTTagCompound config = new NBTTagCompound();
            node.writeConfig(config);
            tag.setTag("Config", config);
            tag.setString("Device", node.id);
            NBTTagList upgrades = new NBTTagList();
            for (int i = node.slots(); i < node.getSizeInventory(); i++) {
                RSKey key = RSKey.of(node.getStackInSlot(i));
                if (key != null) upgrades.appendTag(key.write());
            }
            tag.setTag("Upgrades", upgrades);
            if (!RSNodeData.fitsItemPacket(tag)) {
                player.addChatMessage(new ChatComponentTranslation("refinedstorage.tool.large"));
                return;
            }
            card.setTagCompound(tag);
            player.inventory.markDirty();
            player.addChatMessage(new ChatComponentTranslation("refinedstorage.tool.copied"));
            return;
        }
        if (!node.is(tag.getString("Device"))) {
            player.addChatMessage(new ChatComponentTranslation("refinedstorage.tool.mismatch"));
            return;
        }
        if (node.is("relay") && (!node.allows(player, Permission.BUILD) || !RSAccess.canConnect(node, player))) return;
        node.readConfig(tag.getCompoundTag("Config"));
        if (node.allows(player, Permission.INSERT)) {
            NBTTagList upgrades = tag.getTagList("Upgrades", 10);
            for (int i = 0; i < Math.min(node.upgradeSlots(), upgrades.tagCount()); i++) {
                RSKey key = RSKey.read(upgrades.getCompoundTagAt(i));
                if (key == null) continue;
                for (int slot = 0; slot < player.inventory.mainInventory.length; slot++) {
                    ItemStack stack = player.inventory.getStackInSlot(slot);
                    if (stack == null || !key.equals(RSKey.of(stack))) continue;
                    for (int j = node.slots(); j < node.getSizeInventory(); j++) {
                        if (node.getStackInSlot(j) == null && node.isItemValidForSlot(j, stack)) {
                            node.setInventorySlotContents(j, player.inventory.decrStackSize(slot, 1));
                            break;
                        }
                    }
                    break;
                }
            }
        }
        node.changed();
        player.addChatMessage(new ChatComponentTranslation("refinedstorage.tool.applied"));
    }
}
