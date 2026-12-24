package com.refinedmods.refinedstorage.legacy;

import java.util.List;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IIcon;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.refinedmods.refinedstorage.legacy.automation.RSRegulator;
import com.refinedmods.refinedstorage.legacy.craft.RSPattern;
import com.refinedmods.refinedstorage.legacy.render.RSRender;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.storage.RSStorage;
import com.refinedmods.refinedstorage.legacy.wireless.RSWireless;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public class RSItem extends Item {

    public final String id;

    public RSItem(String id) {
        this.id = id;
        setUnlocalizedName(RefinedStorage.MODID + "." + id);
        if (!id.equals("debug_stick")) setCreativeTab(RefinedStorage.TAB);
        if (RSContent.isDisk(id) || RSContent.isWireless(id)
            || id.endsWith("_card")
            || id.equals("wrench")
            || id.equals("regulator_upgrade")) setMaxStackSize(1);
    }

    @Override
    public int getItemStackLimit(ItemStack stack) {
        return "pattern".equals(id) && RSPattern.encoded(stack) ? 1 : super.getItemStackLimit(stack);
    }

    @Override
    public boolean doesSneakBypassUse(World world, int x, int y, int z, EntityPlayer player) {
        return world.getBlock(x, y, z) instanceof RSBlock && (id.equals("wrench") || id.equals("configuration_card")
            || id.equals("network_card")
            || RSContent.isWireless(id)
            || id.endsWith("_storage_part"));
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (world.isRemote || player.getCurrentEquippedItem() != stack) return stack;
        if (RSContent.isWireless(id)) RSWireless.open(player, stack);
        else if (id.equals("network_card")) RSWireless.clear(stack, player);
        else if (id.endsWith("_storage_part")) return RSStorage.upgradeHeld(player, stack);
        else if (id.equals("regulator_upgrade")) RSRegulator.use(player, stack);
        else if (id.equals("security_card") || id.equals("fallback_security_card")) RSAccess.useCard(stack, player);
        else if (player.isSneaking()) {
            if (id.equals("pattern")) {
                if (RSPattern.clear(stack)) player.inventory.markDirty();
            } else if (id.equals("configuration_card") && stack.hasTagCompound()) {
                NBTTagCompound tag = stack.getTagCompound();
                tag.removeTag("Config");
                tag.removeTag("Device");
                tag.removeTag("Upgrades");
                if (tag.hasNoTags()) stack.setTagCompound(null);
                player.inventory.markDirty();
                player.addChatMessage(new ChatComponentTranslation("refinedstorage.tool.cleared"));
            } else if (RSContent.isDisk(id)) return disassemble(player, stack, id);
        }
        return stack;
    }

    static ItemStack disassemble(EntityPlayer player, ItemStack medium, String id) {
        if (player.worldObj.isRemote || id.startsWith("creative_")
            || medium.stackSize != 1
            || player.getCurrentEquippedItem() != medium) return medium;
        if ((medium.hasTagCompound() && medium.getTagCompound()
            .hasKey("CraftRecovery")) || !RSStorage.removeIfEmpty(player.worldObj, medium)) {
            player.addChatMessage(new ChatComponentTranslation("refinedstorage.tool.occupied"));
            return medium;
        }
        if (RSContent.isDisk(id)) {
            returnMaterial(player, RSContent.stack("storage_housing", 1));
        } else {
            // Match WorkbenchRecipes.media, including the materials outside the casing.
            returnMaterial(player, RSContent.stack("machine_casing", 1));
            returnMaterial(player, RSContent.stack("quartz_enriched_iron", 6));
            returnMaterial(player, new ItemStack(Items.redstone));
        }
        return RSContent.stack(id.substring(0, id.lastIndexOf('_') + 1) + "part", 1);
    }

    private static void returnMaterial(EntityPlayer player, ItemStack material) {
        player.inventory.addItemStackToInventory(material);
        if (material.stackSize > 0) player.dropPlayerItemWithRandomChoice(material, false);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> lines, boolean advanced) {
        if (RSContent.isDisk(id)) storageInfo(stack, id, lines);
        if (id.endsWith("_storage_part")) RSStorage.tooltip(stack, lines);
        if (id.equals("pattern")) RSPattern.tooltip(stack, lines);
        if (id.equals("network_card") || RSContent.isWireless(id)) RSWireless.tooltip(stack, lines);
        if (id.equals("security_card") || id.equals("fallback_security_card")) RSAccess.tooltip(stack, lines);
        if (id.equals("regulator_upgrade")) RSRegulator.tooltip(stack, lines);
        if (id.equals("wrench") || id.equals("configuration_card")) {
            lines.add(StatCollector.translateToLocal("refinedstorage.tool." + id));
        }
        if (id.equals("configuration_card") && stack.hasTagCompound()) {
            String type = stack.getTagCompound()
                .getString("Device");
            if (RSContent.block(type) != null)
                lines.add(StatCollector.translateToLocal("tile.refinedstorage." + type + ".name"));
        }
    }

    @SideOnly(Side.CLIENT)
    static void storageInfo(ItemStack stack, String id, List<String> lines) {
        long capacity = RSStorage.capacity(id);
        lines.add(
            StatCollector.translateToLocalFormatted(
                RSStorage.isFluid(id) ? "refinedstorage.tool.fluids" : "refinedstorage.tool.items",
                Long.toString(RSStorage.stored(stack)),
                capacity == Long.MAX_VALUE ? "∞" : Long.toString(capacity)));
        if (capacity != Long.MAX_VALUE) lines.add(StatCollector.translateToLocal("refinedstorage.tool.disassemble"));
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister register) {
        itemIcon = RSRender.registerItemIcons(register, id);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getIcon(ItemStack stack, int pass) {
        return RSRender.itemIcon(id, stack);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getIconIndex(ItemStack stack) {
        return RSRender.itemIcon(id, stack);
    }
}
