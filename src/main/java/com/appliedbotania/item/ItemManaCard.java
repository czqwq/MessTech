package com.appliedbotania.item;

import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.StatCollector;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

import com.appliedbotania.pool.InterfacePools;

import appeng.api.config.SecurityPermissions;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.util.DimensionalCoord;
import appeng.helpers.IInterfaceHost;
import appeng.util.Platform;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public final class ItemManaCard extends Item {

    public final int rate;

    public ItemManaCard(int rate) {
        this.rate = rate;
    }

    @Override
    public boolean onItemUseFirst(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        if (rate != 0 || !player.isSneaking()
            || world.isRemote
            || stack.stackSize <= 0
            || !player.canPlayerEdit(x, y, z, side, stack)) return false;
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile == null || !Platform.hasPermissions(new DimensionalCoord(tile), player)) return false;
        var selected = Platform.selectPartFromTE(tile, Vec3.createVectorHelper(hitX, hitY, hitZ));
        Object target = selected == null ? tile : selected.part;
        if (!(target instanceof IInterfaceHost host) || host.getInterfaceDuality() == null) return false;
        var node = host.getActionableNode();
        if (node == null || node.getGrid() == null) return false;
        ISecurityGrid security = node.getGrid()
            .getCache(ISecurityGrid.class);
        if (!security.hasPermission(player, SecurityPermissions.BUILD)) return false;
        var slots = host.getInterfaceDuality()
            .getUpgrades();
        if (slots == null || InterfacePools.hasCard(slots)) return false;
        for (int i = 0; i < slots.getSizeInventory(); i++) {
            if (slots.getStackInSlot(i) != null || !slots.isItemValidForSlot(i, stack)) continue;
            ItemStack card = stack.copy();
            card.stackSize = 1;
            slots.setInventorySlotContents(i, card);
            if (!player.capabilities.isCreativeMode) stack.stackSize--;
            host.saveChanges();
            InterfacePools.track(host);
            return true;
        }
        return false;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
        lines.add(
            rate == 0 ? StatCollector.translateToLocal("appliedbotania.tooltip.pool_card")
                : StatCollector.translateToLocalFormatted("appliedbotania.tooltip.mana_card_rate", rate));
    }
}
