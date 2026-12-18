package com.MessTech.common.machine.AIC;

import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.MultiblockTooltipBuilder;
import tectech.recipe.TecTechRecipeMaps;

/** AIC 等离子模块：神锻配方的四倍产量，固定 1 tick，INT 并行。 */
public class MTAICPlasmaModule extends MTEAICModuleBase {

    private GTRecipe sourceRecipe;
    private GTRecipe boostedRecipe;

    @Override
    protected int getCycleDuration() {
        return 1;
    }

    @Override
    protected int getWirelessEnergyDivisor() {
        return 4;
    }

    @Override
    protected boolean hasExpandedParallelPower() {
        return true;
    }

    @Override
    protected GTRecipe getProcessingRecipe(GTRecipe recipe) {
        if (sourceRecipe != recipe) {
            boostedRecipe = recipe.copy();
            for (ItemStack output : boostedRecipe.mOutputs) {
                if (output != null) output.stackSize = Math.multiplyExact(output.stackSize, 4);
            }
            for (FluidStack output : boostedRecipe.mFluidOutputs) {
                if (output != null) output.amount = Math.multiplyExact(output.amount, 4);
            }
            sourceRecipe = recipe;
        }
        return boostedRecipe;
    }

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
            .addInfo(StatCollector.translateToLocal("machine.aic.module.boosted.stats"))
            .addInfo(StatCollector.translateToLocal("machine.aic.module.boosted.energy"))
            .addInfo(StatCollector.translateToLocal("machine.aic.module.requirements"))
            .addStructureInfo(StatCollector.translateToLocal("machine.aic.module.structure"))
            .toolTipFinisher();
    }
}
