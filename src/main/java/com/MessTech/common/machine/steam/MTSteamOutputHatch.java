package com.MessTech.common.machine.steam;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;
import static net.minecraft.util.StatCollector.translateToLocal;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.enums.Materials;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import gregtech.api.util.GTModHandler;

/** Steam-only boiler output with GT's native automatic ejection and output backpressure. */
@IMetaTileEntity.SkipGenerateDescription
public final class MTSteamOutputHatch extends MTEHatchOutput {

    public MTSteamOutputHatch(int id, String name, String regionalName) {
        super(id, name, regionalName, 2);
    }

    private MTSteamOutputHatch(String name, String[] description, ITexture[][][] textures) {
        super(name, 2, description, textures);
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTSteamOutputHatch(mName, mDescriptionArray, mTextures);
    }

    @Override
    public String[] getDescription() {
        return new String[] { translateToLocal("messtech.steam.hatch.output"),
            translateToLocalFormatted("messtech.steam.hatch.capacity", formatNumber(getCapacity())) };
    }

    @Override
    public int getCapacity() {
        return 1_000_000;
    }

    @Override
    public boolean acceptsFluidLock(Fluid fluid) {
        return fluid == Materials.Steam.mGas;
    }

    @Override
    public boolean isEmptyAndAcceptsAnyFluid() {
        return false;
    }

    @Override
    public boolean isFluidInputAllowed(FluidStack fluid) {
        return canStoreFluid(fluid);
    }

    @Override
    public boolean canStoreFluid(FluidStack fluid) {
        return GTModHandler.isSteam(fluid) && super.canStoreFluid(fluid);
    }
}
