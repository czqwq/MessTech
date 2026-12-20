package com.refinedmods.refinedstorage.legacy.automation;

import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.menu.RSMenu;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** One target per upgrade, as in RegulatorUpgradeItem. Store absolute item counts or millibuckets. */
public final class RSRegulator {

    private static final String SETTING = "RegulatedStock";

    private RSRegulator() {}

    public static boolean use(EntityPlayer player, ItemStack stack) {
        if (!"regulator_upgrade".equals(RSContent.id(stack))) return false;
        if (player.worldObj.isRemote || stack.stackSize != 1) return true;
        if (player.isSneaking()) {
            set(stack, null, 0);
            player.inventory.markDirty();
            player.addChatMessage(new ChatComponentTranslation("refinedstorage.regulator.cleared"));
        } else {
            RSMenu.openRegulator(player, stack);
        }
        return true;
    }

    static void set(ItemStack upgrade, RSKey key, long amount) {
        if (key == null) {
            if (upgrade.hasTagCompound()) {
                upgrade.getTagCompound()
                    .removeTag(SETTING);
                if (upgrade.getTagCompound()
                    .hasNoTags()) upgrade.setTagCompound(null);
            }
            return;
        }
        NBTTagCompound value = new NBTTagCompound();
        value.setTag("Resource", key.write());
        value.setLong("Amount", Math.max(1, amount));
        if (!upgrade.hasTagCompound()) upgrade.setTagCompound(new NBTTagCompound());
        upgrade.getTagCompound()
            .setTag(SETTING, value);
    }

    public static boolean blank(ItemStack upgrade) {
        return "regulator_upgrade".equals(RSContent.id(upgrade)) && resource(upgrade) == null;
    }

    static RSKey resource(ItemStack upgrade) {
        if (upgrade == null || !upgrade.hasTagCompound()) return null;
        return RSKey.read(
            upgrade.getTagCompound()
                .getCompoundTag(SETTING)
                .getCompoundTag("Resource"));
    }

    static long amount(ItemStack upgrade) {
        if (upgrade == null || !upgrade.hasTagCompound()) return 1;
        return Math.max(
            1,
            upgrade.getTagCompound()
                .getCompoundTag(SETTING)
                .getLong("Amount"));
    }

    static long desired(RSNode node, RSKey key) {
        boolean blank = false;
        boolean fuzzy = node.config.getBoolean("fuzzy");
        for (int i = node.slots(); i < node.getSizeInventory(); i++) {
            ItemStack upgrade = node.getStackInSlot(i);
            if (!"regulator_upgrade".equals(RSContent.id(upgrade))) continue;
            RSKey configured = resource(upgrade);
            if (configured == null) blank = true;
            else if (configured.matches(key, fuzzy)) return amount(upgrade);
        }
        // An unconfigured upgrade also supports editing the stock target in the device's own filter slots.
        if (blank) {
            for (int i = 0; i < node.filterSlots(); i++) {
                if (key.matches(node.filters[i], fuzzy)) return node.amounts[i];
            }
        }
        return 0;
    }

    @SideOnly(Side.CLIENT)
    public static void tooltip(ItemStack stack, List<String> lines) {
        if (!"regulator_upgrade".equals(RSContent.id(stack))) return;
        RSKey key = resource(stack);
        if (key == null) {
            lines.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("refinedstorage.regulator.blank"));
        } else {
            lines.add(
                EnumChatFormatting.AQUA + StatCollector.translateToLocalFormatted(
                    key.isFluid() ? "refinedstorage.regulator.fluid" : "refinedstorage.regulator.item",
                    key.name(),
                    Long.toString(amount(stack))));
        }
        lines.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("refinedstorage.regulator.hint"));
    }
}
