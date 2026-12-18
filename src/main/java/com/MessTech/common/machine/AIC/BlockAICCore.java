package com.MessTech.common.machine.AIC;

import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * AIC 的“协议核心”渲染锚点方块：没有碰撞、没有方块渲染，只在 {@link TileEntityAICCore} 上挂
 * {@link RenderAICCore} 绘制等离子核心球与三道旋转绕组环。
 * <p>
 * 结构字母 '8' 只预留空间。成型时主机自动放置，拆除或失效时移除本机的锚点。
 */
public class BlockAICCore extends Block {

    public BlockAICCore() {
        super(Material.iron);
        setBlockName("messtech.aicCore");
        setBlockTextureName("gregtech:iconsets/MACHINE_UXV_SIDE");
        setLightLevel(1.0F);
        // Legacy unbound anchors must remain removable even when their controller was already dismantled.
        setHardness(0.5F);
        setResistance(6000000.0F);
        setStepSound(soundTypeMetal);
    }

    @Override
    public int quantityDropped(Random random) {
        return 0;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerBlockIcons(IIconRegister register) {
        blockIcon = register.registerIcon(getTextureName());
    }

    @Override
    public int getRenderType() {
        return -1;
    }

    @Override
    public boolean isOpaqueCube() {
        return false;
    }

    @Override
    public boolean renderAsNormalBlock() {
        return false;
    }

    @Override
    public boolean hasTileEntity(int metadata) {
        return true;
    }

    @Override
    public TileEntity createTileEntity(World world, int metadata) {
        return new TileEntityAICCore();
    }

    @Override
    public AxisAlignedBB getCollisionBoundingBoxFromPool(World world, int x, int y, int z) {
        return null;
    }
}
