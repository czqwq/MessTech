package com.MessTech.common.machine.steam;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;

public final class MTHugeSteamInputHatch extends MTSteamInputHatch {

    public MTHugeSteamInputHatch(int id, String name, String regionalName) {
        super(id, name, regionalName, 3, Integer.MAX_VALUE);
    }

    private MTHugeSteamInputHatch(String name, String[] description, ITexture[][][] textures) {
        super(name, description, textures, 3, Integer.MAX_VALUE);
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTHugeSteamInputHatch(mName, mDescriptionArray, mTextures);
    }
}
