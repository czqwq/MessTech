package com.MessTech.common.machine.AIC;

import net.minecraft.util.StatCollector;

import com.MessTech.common.recipe.MTRecipeMaps;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.MultiblockTooltipBuilder;

/**
 * AIC 奇异模块：使用转换后的 AIC 奇异配方池（{@link MTRecipeMaps#aicExoticModuleRecipes}）。
 * 电路板 1 → 磁物质 1000 L；电路板 2 → 简并态 576 L；固定 1 秒、INT 并行、无线耗电。
 */
public class MTAICExoticModule extends MTEAICModuleBase {

    public MTAICExoticModule(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public MTAICExoticModule(String aName) {
        super(aName);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTAICExoticModule(mName);
    }

    @Override
    public AICModuleGroup getModuleGroup() {
        return AICModuleGroup.EXOTIC;
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return MTRecipeMaps.aicExoticModuleRecipes;
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        return new MultiblockTooltipBuilder()
            .addMachineType(StatCollector.translateToLocal("machine.aic.exoticmodule.machinetype"))
            .addInfo(StatCollector.translateToLocal("machine.aic.exoticmodule.info"))
            .addInfo(StatCollector.translateToLocal("machine.aic.exoticmodule.circuit1"))
            .addInfo(StatCollector.translateToLocal("machine.aic.exoticmodule.circuit2"))
            .addInfo(StatCollector.translateToLocal("machine.aic.module.stats"))
            .addStructureInfo(StatCollector.translateToLocal("machine.aic.module.structure"))
            .toolTipFinisher();
    }
}
