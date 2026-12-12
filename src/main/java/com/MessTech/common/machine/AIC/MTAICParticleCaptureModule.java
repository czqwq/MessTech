package com.MessTech.common.machine.AIC;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.RecipeMetadataKey;
import gregtech.api.util.GTRecipe;

/** Beam-crafter material conversion; wireless EU replaces the two metadata-only beam inputs. */
public final class MTAICParticleCaptureModule extends MTAICIndustrialModule {

    private static final RecipeMap<?>[] MODES = { RecipeMaps.beamcrafterRecipes };

    public MTAICParticleCaptureModule(int id, String name, String regional) {
        super(id, name, regional);
    }

    public MTAICParticleCaptureModule(String name) {
        super(name);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTAICParticleCaptureModule(mName);
    }

    @Override
    public AICModuleGroup getModuleGroup() {
        return AICModuleGroup.PARTICLE;
    }

    @Override
    public RecipeMap<?>[] recipeModes() {
        return MODES.clone();
    }

    @Override
    protected String moduleKey() {
        return "machine.aic.particle";
    }

    @Override
    protected int speed(GTRecipe recipe) {
        return 64;
    }

    @Override
    protected int energyNumerator(GTRecipe recipe, int parallel) {
        return 4;
    }

    @Override
    protected int energyDenominator(GTRecipe recipe, int parallel) {
        return 1;
    }

    @Override
    protected boolean permitsMetadata(RecipeMetadataKey<?> key) {
        // Particle IDs and required amounts are metadata, never ordinary material inputs.
        return key == RecipeMaps.BEAMCRAFTER_METADATA || super.permitsMetadata(key);
    }

}
