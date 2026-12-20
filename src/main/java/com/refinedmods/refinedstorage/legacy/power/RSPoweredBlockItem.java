package com.refinedmods.refinedstorage.legacy.power;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.refinedmods.refinedstorage.legacy.RSBlockItem;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public final class RSPoweredBlockItem extends RSBlockItem implements PowerItem {

    public RSPoweredBlockItem(Block block) {
        super(block);
        setMaxStackSize(1);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> lines, boolean advanced) {
        super.addInformation(stack, player, lines, advanced);
        RSEnergy.tooltip(stack, lines);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void getSubItems(Item item, CreativeTabs tab, List<ItemStack> list) {
        super.getSubItems(item, tab, list);
        RSEnergy.appendCharged(item, list);
    }

    @Override
    public boolean showDurabilityBar(ItemStack stack) {
        return RSEnergy.showBar(stack);
    }

    @Override
    public double getDurabilityForDisplay(ItemStack stack) {
        return RSEnergy.bar(stack);
    }
}
