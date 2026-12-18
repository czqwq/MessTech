package com.MessTech.common.machine.steam;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;

public final class MTLargeSteamInputHatch extends MTSteamInputHatch {

    public MTLargeSteamInputHatch(int id, String name, String regionalName) {
        super(id, name, regionalName, 2, 1_000_000);
    }

    private MTLargeSteamInputHatch(String name, String[] description, ITexture[][][] textures) {
        super(name, description, textures, 2, 1_000_000);
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTLargeSteamInputHatch(mName, mDescriptionArray, mTextures);
    }
}
