package com.MessTech.common.block;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.GregTechAPI;

/**
 * AIC 的“协议核心”渲染锚点方块：没有碰撞、没有方块渲染，只在 {@link TileEntityAICCore} 上挂
 * {@link com.MessTech.common.render.RenderAICCore} 绘制等离子核心球与三道旋转绕组环。
 * <p>
 * 它像 Tectech Godforge 的隐形渲染方块一样参与结构校验（结构字母 '8'），由结构自动建造放置；
 * 物品图标借用 UXV 机壳贴图，玩家在 NEI 里能取到但世界内不可见。
 */
public class BlockAICCore extends Block {

    public BlockAICCore() {
        super(Material.iron);
        setBlockName("messtech.aicCore");
        setBlockTextureName("gregtech:iconsets/MACHINE_UXV_SIDE");
        setLightLevel(1.0F);
        setHardness(-1.0F);
        setResistance(6000000.0F);
        setStepSound(soundTypeMetal);
        setCreativeTab(GregTechAPI.TAB_GREGTECH);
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
