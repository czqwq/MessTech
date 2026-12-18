package com.MessTech.common.machine.AIC;

import net.minecraft.nbt.NBTTagCompound;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTRecipe;

/** Steady-state credit is earned only by completed, paid processing ticks. */
public final class MTAICContinuousChemicalModule extends MTAICIndustrialModule {

    private static final RecipeMap<?>[] MODES = { RecipeMaps.multiblockChemicalReactorRecipes,
        RecipeMaps.crackingRecipes, RecipeMaps.chemicalDehydratorRecipes, RecipeMaps.mixerRecipes };
    private static final int[] SPEEDS = { 32, 48, 64, 96, 128 };
    private NBTTagCompound steadyRecipe = new NBTTagCompound();
    private int steadyTicks;
    private int idleTicks;

    public MTAICContinuousChemicalModule(int id, String name, String regional) {
        super(id, name, regional);
    }

    public MTAICContinuousChemicalModule(String name) {
        super(name);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTAICContinuousChemicalModule(mName);
    }

    @Override
    public AICModuleGroup getModuleGroup() {
        return AICModuleGroup.CHEMICAL;
    }

    @Override
    public RecipeMap<?>[] recipeModes() {
        return MODES.clone();
    }

    @Override
    protected String moduleKey() {
        return "machine.aic.chemical";
    }

    private int level(GTRecipe recipe) {
        return steadyRecipe.equals(recipeIdentity(recipe)) ? steadyTicks / 200 : 0;
    }

    @Override
    protected int speed(GTRecipe recipe) {
        return SPEEDS[level(recipe)];
    }

    @Override
    protected int energyNumerator(GTRecipe recipe, int parallel) {
        return 8 - level(recipe);
    }

    @Override
    protected int energyDenominator(GTRecipe recipe, int parallel) {
        return 16;
    }

    @Override
    protected void onBatchStarted(GTRecipe recipe, NBTTagCompound identity) {
        if (!steadyRecipe.equals(identity)) {
            steadyRecipe = (NBTTagCompound) identity.copy();
            steadyTicks = 0;
        }
        idleTicks = 0;
    }

    @Override
    protected void onWorkingTick() {
        idleTicks = 0;
    }

    @Override
    protected void onBatchFinished(int elapsed, int mode) {
        steadyTicks = (int) Math.min(800L, (long) steadyTicks + elapsed);
    }

    @Override
    protected void onModeChanged() {
        steadyRecipe = new NBTTagCompound();
        steadyTicks = idleTicks = 0;
    }

    @Override
    protected void onIdleTick() {
        if (steadyTicks == 0) return;
        idleTicks = Math.min(200, idleTicks + 1);
        markDirty();
        if (idleTicks >= 200) {
            steadyTicks = Math.max(0, steadyTicks - 200);
            idleTicks = 100;
            markDirty();
        }
    }

    @Override
    public int mechanismValue() {
        return steadyTicks / 200;
    }

    @Override
    public String mechanismKey() {
        return "aic.industrial.mechanism.chemical";
    }

    @Override
    protected void writeMechanism(NBTTagCompound tag) {
        tag.setTag("steadyRecipe", steadyRecipe);
        tag.setInteger("steadyTicks", steadyTicks);
        tag.setInteger("idleTicks", idleTicks);
    }

    @Override
    protected void readMechanism(NBTTagCompound tag) {
        steadyRecipe = tag.getCompoundTag("steadyRecipe");
        steadyTicks = Math.max(0, Math.min(800, tag.getInteger("steadyTicks")));
        idleTicks = Math.max(0, Math.min(200, tag.getInteger("idleTicks")));
    }
}
