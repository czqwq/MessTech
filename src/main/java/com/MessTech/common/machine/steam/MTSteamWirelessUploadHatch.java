package com.MessTech.common.machine.steam;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;
import static net.minecraft.util.StatCollector.translateToLocal;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.enums.Materials;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTUtility;

/** GT output transactions and external pipes write to the same persisted tank. Only its server tick uploads. */
@IMetaTileEntity.SkipGenerateDescription
public final class MTSteamWirelessUploadHatch extends MTEHatchOutput {

    public MTSteamWirelessUploadHatch(int id, String name, String regionalName) {
        super(id, name, regionalName, 3);
    }

    private MTSteamWirelessUploadHatch(String name, String[] description, ITexture[][][] textures) {
        super(name, 3, description, textures);
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTSteamWirelessUploadHatch(mName, mDescriptionArray, mTextures);
    }

    @Override
    public String[] getDescription() {
        return new String[] { translateToLocal("messtech.steam.hatch.upload"),
            translateToLocal("messtech.steam.hatch.upload.rates"),
            translateToLocalFormatted("messtech.steam.hatch.capacity", formatNumber(getCapacity())) };
    }

    @Override
    public ConnectionType getConnectionType() {
        return ConnectionType.WIRELESS;
    }

    @Override
    public ITexture[] getTexturesActive(ITexture base) {
        return new ITexture[] { base, Textures.BlockIcons.OVERLAYS_ENERGY_ON_WIRELESS[mTier + 1] };
    }

    @Override
    public ITexture[] getTexturesInactive(ITexture base) {
        return getTexturesActive(base);
    }

    @Override
    public int getCapacity() {
        return Integer.MAX_VALUE;
    }

    @Override
    public boolean isLiquidInput(ForgeDirection side) {
        return true;
    }

    @Override
    public boolean isLiquidOutput(ForgeDirection side) {
        return false;
    }

    @Override
    public boolean canTankBeEmptied() {
        return false;
    }

    @Override
    public boolean doesFillContainers() {
        return false;
    }

    @Override
    public boolean isEmptyAndAcceptsAnyFluid() {
        return false;
    }

    @Override
    public boolean acceptsFluidLock(Fluid fluid) {
        return fluid != null && steamMultiplier(new FluidStack(fluid, 1)) > 0;
    }

    @Override
    public boolean canStoreFluid(FluidStack fluid) {
        return steamMultiplier(fluid) > 0 && super.canStoreFluid(fluid);
    }

    @Override
    public boolean doesEmptyContainers() {
        return true;
    }

    @Override
    public boolean allowPutStack(IGregTechTileEntity tile, int index, ForgeDirection side, ItemStack stack) {
        return side == tile.getFrontFacing() && index == getInputSlot()
            && isFluidInputAllowed(GTUtility.getFluidForFilledItem(stack, true));
    }

    @Override
    public boolean isFluidInputAllowed(FluidStack fluid) {
        return canStoreFluid(fluid);
    }

    static long steamMultiplier(FluidStack fluid) {
        if (fluid == null || fluid.getFluid() == null) return 0L;
        if (fluid.getFluid() == Materials.DenseSupercriticalSteam.mGas) return 1_000L;
        if (GTModHandler.isSuperHeatedSteam(fluid)) return 100L;
        if (GTModHandler.isAnySteam(fluid)) return 1L;
        return 0L;
    }

    @Override
    public void onPostTick(IGregTechTileEntity tile, long tick) {
        if (!tile.isServerSide()) return;
        // Replace MTEHatchOutput's physical auto-ejection, retaining its output-space notification.
        if (tile.isAllowedToWork() && mFluid != null && mFluid.amount > 0) {
            long litres = steamMultiplier(mFluid) * mFluid.amount;
            if (litres > 0 && MTSteamNetworkRuntime.addSteam(tile.getOwnerUuid(), litres)) {
                mFluid = null;
                tile.markDirty();
            }
        }
        detectInventoryChange();
    }
}
