package com.MessTech.common.machine.AIC;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTRecipe;

/** Exact expected-yield remainders are isolated by complete native recipe identity and output position. */
public final class MTAICPhaseSeparationModule extends MTAICIndustrialModule {

    public static final int MAX_REMAINDER_RECIPES = 256;
    private static final RecipeMap<?>[] MODES = { RecipeMaps.distillationTowerRecipes, RecipeMaps.centrifugeRecipes,
        RecipeMaps.thermalCentrifugeRecipes, RecipeMaps.electrolyzerRecipes, RecipeMaps.sifterRecipes };
    private final Map<NBTTagCompound, int[]> remainders = new LinkedHashMap<>();
    private boolean averageOutputs;
    private int fallback;

    public MTAICPhaseSeparationModule(int id, String name, String regional) {
        super(id, name, regional);
    }

    public MTAICPhaseSeparationModule(String name) {
        super(name);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTAICPhaseSeparationModule(mName);
    }

    @Override
    public AICModuleGroup getModuleGroup() {
        return AICModuleGroup.SEPARATION;
    }

    @Override
    public RecipeMap<?>[] recipeModes() {
        return MODES.clone();
    }

    @Override
    protected String moduleKey() {
        return "machine.aic.separation";
    }

    @Override
    protected int speed(GTRecipe recipe) {
        return 128;
    }

    @Override
    protected int energyNumerator(GTRecipe recipe, int parallel) {
        return 1;
    }

    @Override
    protected int energyDenominator(GTRecipe recipe, int parallel) {
        return 4;
    }

    public boolean averageOutputs() {
        return averageOutputs;
    }

    public void setAverageOutputs(boolean value) {
        if (hasIndustrialTask() || averageOutputs == value) return;
        averageOutputs = value;
        fallback = 0;
        markDirty();
    }

    public int fallbackReason() {
        return fallback;
    }

    @Override
    protected boolean usesAverageOutputs(GTRecipe recipe, NBTTagCompound identity) {
        return averageOutputs && !hasProbabilisticInputs(recipe)
            && (remainders.containsKey(identity) || remainders.size() < MAX_REMAINDER_RECIPES
                || !hasProbabilisticOutputs(recipe));
    }

    @Override
    protected int[] outputRemainders(NBTTagCompound identity, int slots) {
        int[] previous = remainders.get(identity);
        return previous == null ? new int[slots] : Arrays.copyOf(previous, slots);
    }

    @Override
    protected void commitOutputs(GTRecipe recipe, NBTTagCompound identity, OutputPlan plan) {
        fallback = !averageOutputs || plan.averaged ? 0 : hasProbabilisticInputs(recipe) ? 1 : 2;
        if (plan.averaged && hasProbabilisticOutputs(recipe)) {
            remainders.put((NBTTagCompound) identity.copy(), plan.remainders);
        }
    }

    @Override
    public int mechanismValue() {
        return remainders.size();
    }

    @Override
    public String mechanismKey() {
        return averageOutputs ? "aic.industrial.mechanism.separation.average" : "";
    }

    @Override
    protected void writeMechanism(NBTTagCompound tag) {
        tag.setBoolean("averageOutputs", averageOutputs);
        tag.setInteger("fallback", fallback);
        NBTTagList records = new NBTTagList();
        remainders.forEach((identity, values) -> {
            NBTTagCompound row = new NBTTagCompound();
            row.setTag("recipe", identity);
            row.setIntArray("values", values);
            records.appendTag(row);
        });
        tag.setTag("remainders", records);
    }

    @Override
    protected void readMechanism(NBTTagCompound tag) {
        averageOutputs = tag.getBoolean("averageOutputs");
        fallback = Math.max(0, Math.min(2, tag.getInteger("fallback")));
        remainders.clear();
        NBTTagList records = tag.getTagList("remainders", 10);
        for (int i = 0; i < Math.min(records.tagCount(), MAX_REMAINDER_RECIPES); i++) {
            NBTTagCompound row = records.getCompoundTagAt(i);
            int[] values = row.getIntArray("values");
            for (int j = 0; j < values.length; j++) values[j] = Math.max(0, Math.min(9999, values[j]));
            remainders.put(row.getCompoundTag("recipe"), values);
        }
    }
}
