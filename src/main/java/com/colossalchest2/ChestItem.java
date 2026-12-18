package com.colossalchest2;

import static com.colossalchest2.ColossalChests.*;

import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.colossalchest2.api.upgrade.ChestUpgrade;
import com.colossalchest2.config.TableSync;

import cpw.mods.fml.common.registry.GameRegistry;

public final class ChestItem extends Item {

    public final ChestUpgrade upgrade;

    ChestItem(String name, ChestUpgrade upgrade) {
        this.upgrade = upgrade;
        setCreativeTab(TAB);
        String domain = upgrade == null ? ID
            : upgrade.getId()
                .getResourceDomain();
        setUnlocalizedName(domain + "." + name);
        setTextureName(domain + ":" + name);
        setMaxStackSize(1);
        GameRegistry.registerItem(this, name);
    }

    @Override
    public String getItemStackDisplayName(ItemStack stack) {
        // Some resource packs also translate the bare 1.21 key. Append the legacy suffix before translating.
        return StatCollector.translateToLocal(getUnlocalizedName(stack) + ".name")
            .trim();
    }

    public static Tier target(ItemStack stack) {
        if (!stack.hasTagCompound() || !stack.getTagCompound()
            .hasKey("target")) return null;
        if (stack.getTagCompound()
            .hasKey("target", 8))
            return Tier.find(
                stack.getTagCompound()
                    .getString("target"));
        int id = stack.getTagCompound()
            .getInteger("target");
        return id >= 0 && id < Tier.BUILT_IN.size() ? Tier.BUILT_IN.get(id) : null;
    }

    public static void select(ItemStack stack, Tier tier) {
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        stack.getTagCompound()
            .setString("target", tier.id.toString());
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (!world.isRemote && upgrade == null) player.openGui(instance, CommonProxy.TOOL, world, 0, 0, 0);
        return stack;
    }

    @Override
    public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
        String key = getUnlocalizedName();
        if (StatCollector.canTranslate(key + ".info")) lines.add(StatCollector.translateToLocal(key + ".info"));
        if (upgrade != null && StatCollector.canTranslate(key + ".effect")) lines.add(
            StatCollector.translateToLocalFormatted(
                key + ".effect",
                TableSync.view()
                    .getUpgrade(upgrade.getId())
                    .value(),
                TableSync.slotLimit()));
        if (upgrade == null) {
            lines.add(StatCollector.translateToLocal(key + ".materials"));
            Tier selected = target(stack);
            if (selected != null) lines.add(new ItemStack(selected.wall).getDisplayName());
        }
    }
}
