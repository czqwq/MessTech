package com.MessTech.common.machine.AIC;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTRecipe;

/** Bulk mechanical forming without material multiplication. */
public final class MTAICPrecisionFormingModule extends MTAICIndustrialModule {

    private static final RecipeMap<?>[] MODES = { RecipeMaps.benderRecipes, RecipeMaps.extruderRecipes,
        RecipeMaps.wiremillRecipes, RecipeMaps.latheRecipes, RecipeMaps.formingPressRecipes, RecipeMaps.cutterRecipes,
        RecipeMaps.fluidSolidifierRecipes };

    public MTAICPrecisionFormingModule(int id, String name, String regional) {
        super(id, name, regional);
    }

    public MTAICPrecisionFormingModule(String name) {
        super(name);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTAICPrecisionFormingModule(mName);
    }

    @Override
    public AICModuleGroup getModuleGroup() {
        return AICModuleGroup.FORMING;
    }

    @Override
    public RecipeMap<?>[] recipeModes() {
        return MODES.clone();
    }

    @Override
    protected String moduleKey() {
        return "machine.aic.forming";
    }

    @Override
    protected int speed(GTRecipe recipe) {
        return 64;
    }

    @Override
    protected int[] parallelBandStarts() {
        return new int[] { 1, 64, 4096, 262144 };
    }

    @Override
    protected int energyNumerator(GTRecipe recipe, int parallel) {
        return parallel >= 64 && parallel < 4096 ? 3 : 1;
    }

    @Override
    protected int energyDenominator(GTRecipe recipe, int parallel) {
        return parallel >= 262144 ? 5 : parallel >= 4096 ? 4 : parallel >= 64 ? 8 : 2;
    }

}
