package com.MessTech.common.machine.AIC;

import net.minecraft.util.StatCollector;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.MultiblockTooltipBuilder;
import tectech.recipe.TecTechRecipeMaps;

/** AIC 等离子模块：使用神锻等离子配方；固定 1 秒、INT 并行、无线耗电。 */
public class MTAICPlasmaModule extends MTEAICModuleBase {

    public MTAICPlasmaModule(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public MTAICPlasmaModule(String aName) {
        super(aName);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTAICPlasmaModule(mName);
    }

    @Override
    public AICModuleGroup getModuleGroup() {
        return AICModuleGroup.PLASMA;
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return TecTechRecipeMaps.godforgePlasmaRecipes;
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        return new MultiblockTooltipBuilder()
            .addMachineType(StatCollector.translateToLocal("machine.aic.plasmamodule.machinetype"))
            .addInfo(StatCollector.translateToLocal("machine.aic.plasmamodule.info"))
            .addInfo(StatCollector.translateToLocal("machine.aic.module.stats"))
            .addStructureInfo(StatCollector.translateToLocal("machine.aic.module.structure"))
            .toolTipFinisher();
    }
}
