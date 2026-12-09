package com.MessTech.common.block;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;

import com.MessTech.common.items.MTItemList;
import com.MessTech.common.machine.AIC.BlockAICCore;
import com.MessTech.common.machine.AIC.TileEntityAICCore;
import com.MessTech.common.thaumcraft.MTEssentiaHatchBlock;
import com.MessTech.common.thaumcraft.MTEssentiaHatchItemBlock;
import com.MessTech.common.thaumcraft.MTEssentiaHatchTileEntity;
import com.MessTech.common.thaumcraft.MTThaumcraftME;
import com.MessTech.common.wireless.MTWirelessContent;

import cpw.mods.fml.common.registry.GameRegistry;

/**
 * Registry of MessTech's standalone structure blocks: the two Assembly Matrix blocks are the tiered 'I' structure
 * element
 * of {@code com.MessTech.common.machine.MTAssFactory} ({@link #assMatrixBlock} Tier 1, {@link #advAssMatrixBlock} Tier
 * 2);
 * the essentia input hatches belong to the Large Essentia Generator structure.
 */
public final class MTBlocks {

    /** Assembly Matrix Block, Tier 1. */
    public static final AssMatrixBlock assMatrixBlock = new AssMatrixBlock();
    /** Advanced Assembly Matrix Block, Tier 2. */
    public static final AdvAssMatrixBlock advAssMatrixBlock = new AdvAssMatrixBlock();
    /** AIC 协议核心渲染锚点（结构字母 '8'；隐形方块，由 TESR 绘制核心球与旋转环）。 */
    public static final BlockAICCore aicCore = new BlockAICCore();
    /** Essentia input hatch of the Large Essentia Generator. */
    public static final MTEssentiaHatchBlock essentiaHatchBlock = new MTEssentiaHatchBlock();
    /** ME essentia input hatch; only registered when Thaumic Energistics is loaded (see {@link MTThaumcraftME}). */
    public static Block essentiaHatchMEBlock;
    /**
     * ME essentia output hatch of the Small Essentia Smeltery; only registered when Thaumic Energistics is loaded (see
     * {@link MTThaumcraftME}).
     */
    public static Block essentiaOutputHatchMEBlock;

    private MTBlocks() {}

    /** Registers the blocks into the {@link GameRegistry}. Called before machine registration. */
    public static void registerBlocks() {
        GameRegistry.registerBlock(assMatrixBlock, "AssMatrixBlock");
        GameRegistry.registerBlock(advAssMatrixBlock, "AdvAssMatrixBlock");
        GameRegistry.registerBlock(essentiaHatchBlock, MTEssentiaHatchItemBlock.class, "essentiaHatch");
        GameRegistry.registerTileEntity(MTEssentiaHatchTileEntity.class, "messtech.essentiaHatch");
        GameRegistry.registerBlock(aicCore, "aicCore");
        GameRegistry.registerTileEntity(TileEntityAICCore.class, "messtech.aicCore");
        MTItemList.MTEssentiaHatch.set(new ItemStack(essentiaHatchBlock, 1));
        MTThaumcraftME.register();
        // The wireless ME network core: a standalone AE2-grid block, not a GT MetaTileEntity (see MTWirelessContent).
        MTWirelessContent.registerBlocks();
        // Ultra dense AE2 controllers (AE2 based, no GT MetaTileEntity): see docs/ultra-ae2.md.
        com.MessTech.common.ae2.MTUltraAeContent.registerBlocks();
    }
}
