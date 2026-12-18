package com.MessTech.common.machine.steam;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import net.minecraftforge.fluids.FluidStack;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.Materials;
import gregtech.api.interfaces.ITexture;
import gregtech.api.util.GTModHandler;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.base.MTEHatchCustomFluidBase;

/** Steam supply hatches keep GT's single tank, NBT and controller inventory-change notifications. */
abstract class MTSteamInputHatch extends MTEHatchCustomFluidBase {

    protected MTSteamInputHatch(int id, String name, String regionalName, int tier, int capacity) {
        super(Materials.Steam.mGas, capacity, id, name, regionalName, tier);
    }

    protected MTSteamInputHatch(String name, String[] description, ITexture[][][] textures, int tier, int capacity) {
        super(Materials.Steam.mGas, capacity, name, tier, description, textures);
    }

    @Override
    public String[] getDescription() {
        return new String[] { translateToLocalFormatted("messtech.steam.hatch.input", GTValues.VN[mTier]),
            translateToLocalFormatted("messtech.steam.hatch.capacity", formatNumber(getCapacity())) };
    }

    @Override
    public boolean isFluidInputAllowed(FluidStack fluid) {
        return GTModHandler.isSteam(fluid);
    }

    @Override
    protected boolean useMui2() {
        return true;
    }
}
