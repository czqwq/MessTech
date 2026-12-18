package com.MessTech.common.ae2;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import appeng.api.AEApi;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartItem;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.GregTechAPI;

/** Item and part for the independent, lossless GT EU P2P channel. */
public final class MTItemSuperconductorP2P extends Item implements IPartItem {

    @SideOnly(Side.CLIENT)
    private IIcon icon;

    public MTItemSuperconductorP2P() {
        setUnlocalizedName("mtSuperconductorP2P");
        setMaxStackSize(64);
        setHasSubtypes(true);
        setCreativeTab(GregTechAPI.TAB_GREGTECH);
        AEApi.instance()
            .partHelper()
            .setItemBusRenderer(this);
    }

    @Nullable
    @Override
    public IPart createPartFromItemStack(ItemStack stack) {
        return new MTPartSuperconductorP2P(stack);
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        return AEApi.instance()
            .partHelper()
            .placeBus(stack, x, y, z, side, player, world);
    }

    @Override
    public String getItemStackDisplayName(ItemStack stack) {
        return StatCollector.translateToLocal(getUnlocalizedName() + ".name");
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void registerIcons(IIconRegister register) {
        icon = register.registerIcon("appliedenergistics2:ItemPart.P2PTunnel");
    }

    @SideOnly(Side.CLIENT)
    @Override
    public IIcon getIconFromDamage(int damage) {
        return icon;
    }

    @SideOnly(Side.CLIENT)
    @Override
    public int getSpriteNumber() {
        return 0;
    }

    @SideOnly(Side.CLIENT)
    @Override
    @SuppressWarnings("rawtypes")
    public void addInformation(ItemStack stack, EntityPlayer player, List tooltip, boolean advanced) {
        tooltip.add(StatCollector.translateToLocal("item.messtech.p2p.superconductor_gt_eu.tooltip"));
    }
}
