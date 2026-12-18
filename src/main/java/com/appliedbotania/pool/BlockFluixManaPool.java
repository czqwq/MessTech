package com.appliedbotania.pool;

import java.util.List;

import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.IIcon;
import net.minecraft.util.StatCollector;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.appliedbotania.BotaniaApplie;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import vazkii.botania.api.BotaniaAPI;
import vazkii.botania.api.wand.IWandHUD;
import vazkii.botania.api.wand.IWandable;
import vazkii.botania.client.core.handler.HUDHandler;

public final class BlockFluixManaPool extends BlockContainer implements IWandable, IWandHUD {

    public int renderId = -1;
    public IIcon inside, trim;

    public BlockFluixManaPool() {
        super(Material.rock);
        setBlockName("appliedbotania.fluix_mana_pool");
        setCreativeTab(BotaniaApplie.TAB);
        setHardness(2F);
        setResistance(10F);
        setBlockTextureName("appliedbotania:fluixpool");
        setBlockBounds(0, 0, 0, 1, .5F, 1);
        BotaniaAPI.blacklistBlockFromMagnet(this, Short.MAX_VALUE);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerBlockIcons(IIconRegister register) {
        super.registerBlockIcons(register);
        inside = register.registerIcon("appliedbotania:fluixpoolinside");
        trim = register.registerIcon("appliedbotania:fluixpoolgreebles");
    }

    public TileFluixManaPool createNewTileEntity(World world, int meta) {
        return new TileFluixManaPool();
    }

    public boolean isOpaqueCube() {
        return false;
    }

    public boolean renderAsNormalBlock() {
        return false;
    }

    public int getRenderType() {
        return renderId;
    }

    public boolean hasComparatorInputOverride() {
        return true;
    }

    public boolean isSideSolid(IBlockAccess world, int x, int y, int z, ForgeDirection side) {
        return side == ForgeDirection.DOWN;
    }

    public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase entity, ItemStack stack) {
        if (!world.isRemote && entity instanceof EntityPlayer player
            && world.getTileEntity(x, y, z) instanceof TileFluixManaPool pool)
            pool.getProxy()
                .setOwner(player);
    }

    public void addCollisionBoxesToList(World world, int x, int y, int z, AxisAlignedBB box, List list, Entity entity) {
        float f = 1F / 16F;
        addBox(world, x, y, z, box, list, 0, 0, 0, 1, f, 1);
        addBox(world, x, y, z, box, list, 0, 0, 0, f, .5F, 1);
        addBox(world, x, y, z, box, list, 1 - f, 0, 0, 1, .5F, 1);
        addBox(world, x, y, z, box, list, 0, 0, 0, 1, .5F, f);
        addBox(world, x, y, z, box, list, 0, 0, 1 - f, 1, .5F, 1);
    }

    private void addBox(World world, int x, int y, int z, AxisAlignedBB mask, List list, double a, double b, double c,
        double d, double e, double f) {
        AxisAlignedBB box = AxisAlignedBB.getBoundingBox(x + a, y + b, z + c, x + d, y + e, z + f);
        if (mask == null || box.intersectsWith(mask)) list.add(box);
    }

    public void onEntityCollidedWithBlock(World world, int x, int y, int z, Entity entity) {
        if (entity instanceof EntityItem item && world.getTileEntity(x, y, z) instanceof TileFluixManaPool pool
            && pool.collideEntityItem(item)) pool.markDispatchable();
    }

    public int getComparatorInputOverride(World world, int x, int y, int z, int side) {
        if (!(world.getTileEntity(x, y, z) instanceof TileFluixManaPool pool) || pool.displayed() == 0) return 0;
        return Math.max(1, (int) (pool.fraction() * 15));
    }

    public boolean onUsedByWand(EntityPlayer player, ItemStack wand, World world, int x, int y, int z, int side) {
        if (!(world.getTileEntity(x, y, z) instanceof TileFluixManaPool pool)) return false;
        pool.onWanded(player, wand);
        pool.markDirty();
        return true;
    }

    @SideOnly(Side.CLIENT)
    public void renderHUD(Minecraft mc, ScaledResolution res, World world, int x, int y, int z) {
        if (!(world.getTileEntity(x, y, z) instanceof TileFluixManaPool pool)) return;
        String state = StatCollector
            .translateToLocal("appliedbotania.status." + (pool.online() ? "online" : "offline"));
        String mode = StatCollector
            .translateToLocal("appliedbotania.action." + (pool.isOutputtingPower() ? "fill" : "deposit"));
        HUDHandler.drawSimpleManaHUD(
            0x7964ff,
            (int) (pool.fraction() * 10000),
            10000,
            getLocalizedName() + " (" + state + " / " + mode + ")",
            res);
        String amount = String.format("%,d / %,d", pool.displayed(), pool.capacity());
        mc.fontRenderer.drawStringWithShadow(
            amount,
            (res.getScaledWidth() - mc.fontRenderer.getStringWidth(amount)) / 2,
            res.getScaledHeight() / 2 + 32,
            0xffffff);
    }
}
