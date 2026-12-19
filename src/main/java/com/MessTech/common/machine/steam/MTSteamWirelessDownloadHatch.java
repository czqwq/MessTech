package com.MessTech.common.machine.steam;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.util.GTModHandler;

/** A network receiver that supplies both steam multiblocks and ordinary fluid pipes from the same buffer. */
@IMetaTileEntity.SkipGenerateDescription
public final class MTSteamWirelessDownloadHatch extends MTEHatchInput {

    public static final int REFILL_INTERVAL = 20;

    public static MTSteamWirelessDownloadHatch findIn(Iterable<MTEHatchInput> inputs) {
        for (MTEHatchInput input : inputs) {
            if (input instanceof MTSteamWirelessDownloadHatch downlink && downlink.isValid()) return downlink;
        }
        return null;
    }

    public MTSteamWirelessDownloadHatch(int id, String name, String regionalName) {
        super(id, 3, name, regionalName, 3);
    }

    private MTSteamWirelessDownloadHatch(String name, String[] description, ITexture[][][] textures) {
        super(name, 3, description, textures);
    }

    @Override
    public int getCapacity() {
        return 1_000_000;
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTSteamWirelessDownloadHatch(mName, mDescriptionArray, mTextures);
    }

    @Override
    public String[] getDescription() {
        return new String[] { translateToLocalFormatted("messtech.steam.hatch.download", REFILL_INTERVAL),
            translateToLocalFormatted("messtech.steam.hatch.download.usage", GTValues.VN[mTier]),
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
    public boolean isLiquidInput(ForgeDirection side) {
        return false;
    }

    @Override
    public boolean canTankBeFilled() {
        return false;
    }

    @Override
    public boolean isFluidInputAllowed(FluidStack fluid) {
        return false;
    }

    @Override
    public boolean doesEmptyContainers() {
        return false;
    }

    @Override
    public boolean doesFillContainers() {
        return true;
    }

    @Override
    public boolean allowPutStack(IGregTechTileEntity tile, int index, ForgeDirection side, ItemStack stack) {
        return side == tile.getFrontFacing() && index == getInputSlot();
    }

    @Override
    public void onFirstTick(IGregTechTileEntity tile) {
        super.onFirstTick(tile);
        refill(tile);
    }

    @Override
    public void onPostTick(IGregTechTileEntity tile, long tick) {
        if (tick > 0 && tick % REFILL_INTERVAL == 0) refill(tile);
        super.onPostTick(tile, tick);
    }

    private void refill(IGregTechTileEntity tile) {
        if (!tile.isServerSide() || !tile.isAllowedToWork()) return;
        if (mFluid != null && (!GTModHandler.isSteam(mFluid) || mFluid.amount < 0)) return;
        int free = getCapacity() - getFluidAmount();
        if (free <= 0) return;
        // Only this server tick mutates the buffer. No physical input can be inserted between debit and credit.
        int received = (int) MTSteamNetworkRuntime.drawSteam(tile.getOwnerUuid(), free);
        if (received <= 0) return;
        if (mFluid == null) mFluid = Materials.Steam.getGas(received);
        else mFluid.amount += received;
        tile.markDirty();
    }
}
