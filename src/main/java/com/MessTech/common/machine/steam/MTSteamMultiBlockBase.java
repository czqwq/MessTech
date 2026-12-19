package com.MessTech.common.machine.steam;

import static gregtech.api.util.GTUtility.validMTEList;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import com.google.common.collect.Iterables;

import gregtech.api.enums.Materials;
import gregtech.api.interfaces.IOutputBus;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.metatileentity.implementations.MTEHatchInputDebug;
import gregtech.api.metatileentity.implementations.MTEHatchMultiInput;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.metatileentity.implementations.MTEHatchVoidBus;
import gregtech.api.util.GTUtility;
import gregtech.common.tileentities.machines.MTEHatchCraftingInputME;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import gregtech.common.tileentities.machines.MTEHatchInputME;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchSolidifier;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.base.MTEHatchCustomFluidBase;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.base.MTESteamMultiBlockBase;

/** Shared overclock controls, steam storage and process I/O for the MessTech steam machines. */
public abstract class MTSteamMultiBlockBase<T extends MTSteamMultiBlockBase<T>> extends MTESteamMultiBlockBase<T> {

    public static final int MAX_STEAM_OVERCLOCK = 4;
    private int steamOverclock;

    protected MTSteamMultiBlockBase(int id, String name, String regionalName) {
        super(id, name, regionalName);
    }

    protected MTSteamMultiBlockBase(String name) {
        super(name);
    }

    public final int getSteamOverclock() {
        return steamOverclock;
    }

    public final void setSteamOverclock(int level) {
        int clamped = Math.max(0, Math.min(MAX_STEAM_OVERCLOCK, level));
        if (steamOverclock == clamped) return;
        steamOverclock = clamped;
        if (getBaseMetaTileEntity() != null && getBaseMetaTileEntity().isServerSide()) {
            getBaseMetaTileEntity().markDirty();
            scheduleRecipeCheckImmediate();
        }
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        tag.setByte("mtSteamOverclock", (byte) steamOverclock);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        steamOverclock = Math.max(0, Math.min(MAX_STEAM_OVERCLOCK, tag.getInteger("mtSteamOverclock")));
    }

    @Override
    public int getMaxEfficiency(ItemStack stack) {
        return 10000;
    }

    @Override
    public boolean addSteamInputFluidHatch(IGregTechTileEntity tile, int casingIndex) {
        if (tile != null && tile.getMetaTileEntity() instanceof MTSteamWirelessDownloadHatch) {
            return addInputHatchToMachineList(tile, casingIndex);
        }
        if (tile == null || !(tile.getMetaTileEntity() instanceof MTEHatchCustomFluidBase hatch)
            || hatch.mLockedFluid != Materials.Steam.mGas) return false;
        return addToMachineListInternal(mSteamInputFluids, hatch, casingIndex);
    }

    /** GT's dedicated steam list only accepts custom locked tanks. Downlinks stay in the regular input list. */
    protected final Iterable<MTEHatch> steamSupplies() {
        return Iterables.concat(
            validMTEList(mSteamInputFluids),
            Iterables.filter(validMTEList(mInputHatches), MTSteamWirelessDownloadHatch.class));
    }

    protected final boolean hasSteamSupply() {
        return !mSteamInputFluids.isEmpty() || MTSteamWirelessDownloadHatch.findIn(mInputHatches) != null;
    }

    private static boolean isPowerSteam(FluidStack fluid) {
        return fluid != null && fluid.amount > 0 && fluid.getFluid() == Materials.Steam.mGas;
    }

    @Override
    public ArrayList<FluidStack> getAllSteamStacks() {
        ArrayList<FluidStack> stacks = new ArrayList<>();
        for (MTEHatch hatch : steamSupplies()) {
            FluidStack fluid = hatch.getFluid();
            if (isPowerSteam(fluid)) stacks.add(fluid);
        }
        return stacks;
    }

    public long getSteamStoredLitres() {
        long stored = 0;
        for (MTEHatch hatch : steamSupplies()) {
            FluidStack fluid = hatch.getFluid();
            if (isPowerSteam(fluid)) stored += fluid.amount;
        }
        return stored;
    }

    public long getSteamCapacityLitres() {
        long capacity = 0;
        for (MTEHatch hatch : steamSupplies()) {
            capacity += hatch.getRealCapacity();
        }
        return capacity;
    }

    // Keep the legacy GT int API safe even when several 2,147,483,647 L hatches are attached.
    @Override
    public int getTotalSteamStored() {
        return (int) Math.min(Integer.MAX_VALUE, getSteamStoredLitres());
    }

    @Override
    public int getTotalSteamCapacity() {
        return (int) Math.min(Integer.MAX_VALUE, getSteamCapacityLitres());
    }

    @Override
    public boolean tryConsumeSteam(int amount) {
        return consumeSteam(amount);
    }

    /** A tick's demand can span multiple hatches. Do not partially drain if their combined supply is short. */
    private boolean consumeSteam(long amount) {
        if (amount < 0 || amount > getSteamStoredLitres()) return false;
        for (MTEHatch hatch : steamSupplies()) {
            if (amount == 0) break;
            FluidStack stored = hatch.getFluid();
            if (!isPowerSteam(stored)) continue;
            FluidStack drained = hatch.drain((int) Math.min(amount, stored.amount), true);
            if (isPowerSteam(drained)) amount -= drained.amount;
        }
        return amount == 0;
    }

    @Override
    public boolean onRunningTick(ItemStack stack) {
        // GT advances the progress counter only for a successful tick. Keep the already paid batch on a supply dip.
        return lEUt >= 0 || consumeSteam(-lEUt);
    }

    // GT's steam parent redirects the single-argument overloads to the power hatches.
    // Keep the ordinary GT paths for recipe ingredients.
    @Override
    public boolean depleteInput(FluidStack fluid) {
        return depleteInput(fluid, false);
    }

    @Override
    public boolean depleteInput(ItemStack stack) {
        return depleteInput(stack, false);
    }

    @Override
    public ArrayList<FluidStack> getStoredFluidsForColor(Optional<Byte> color) {
        ArrayList<FluidStack> fluids = new ArrayList<>();
        Map<Fluid, FluidStack> fromME = new HashMap<>();
        for (MTEHatchInput hatch : validMTEList(mInputHatches)) {
            // A steam machine must not also spend its downlink's power buffer on a recipe ingredient.
            if (hatch instanceof MTSteamWirelessDownloadHatch) continue;
            if (color.isPresent() && hatch.getColor() != -1 && hatch.getColor() != color.get()) continue;
            setHatchRecipeMap(hatch);
            if (hatch instanceof MTEHatchSolidifier) continue;
            if (hatch instanceof MTEHatchMultiInput multi) {
                for (FluidStack fluid : multi.getStoredFluid()) {
                    if (fluid != null) fluids.add(fluid);
                }
            } else if (hatch instanceof MTEHatchInputME me) {
                for (FluidStack fluid : me.getStoredFluids()) {
                    if (fluid != null) fromME.put(fluid.getFluid(), fluid);
                }
            } else if (hatch instanceof MTEHatchInputDebug debug) {
                for (FluidStack fluid : debug.getFluidList()) {
                    if (fluid == null) continue;
                    FluidStack unlimited = fluid.copy();
                    unlimited.amount = Integer.MAX_VALUE;
                    fluids.add(unlimited);
                }
            } else {
                FluidStack fluid = hatch.getFillableStack();
                if (fluid != null) fluids.add(fluid);
            }
        }
        fluids.addAll(fromME.values());
        return fluids;
    }

    @Override
    public ArrayList<ItemStack> getStoredInputsForColor(Optional<Byte> color) {
        ArrayList<ItemStack> inputs = super.getStoredInputsForColor(color);
        Map<GTUtility.ItemId, ItemStack> fromME = new HashMap<>();
        for (MTEHatchInputBus bus : validMTEList(mInputBusses)) {
            if (bus instanceof MTEHatchCraftingInputME) continue;
            if (color.isPresent() && bus.getColor() != -1 && bus.getColor() != color.get()) continue;
            bus.mRecipeMap = getRecipeMap();
            for (int slot = bus.getSizeInventory() - 1; slot >= 0; slot--) {
                ItemStack input = bus.getStackInSlot(slot);
                if (input == null) continue;
                if (bus instanceof MTEHatchInputBusME) fromME.put(GTUtility.ItemId.createNoCopy(input), input);
                else inputs.add(input);
            }
        }
        inputs.addAll(fromME.values());
        return inputs;
    }

    @Override
    public List<IOutputBus> getOutputBusses() {
        List<IOutputBus> outputs = super.getOutputBusses();
        for (MTEHatchOutputBus bus : validMTEList(mOutputBusses)) outputs.add(bus);
        outputs.removeIf(bus -> bus instanceof MTEHatchVoidBus voidBus && !voidBus.isLocked());
        return outputs;
    }

    @Override
    public void updateSlots() {
        super.updateSlots();
        for (MTEHatchInput input : validMTEList(mInputHatches)) input.updateSlots();
        for (MTEHatchInputBus bus : validMTEList(mInputBusses)) bus.updateSlots();
    }

    @Override
    protected void updateHatchTexture() {
        super.updateHatchTexture();
        int id = getCasingTextureId();
        for (MTEHatchInputBus bus : mInputBusses) bus.updateTexture(id);
        for (MTEHatchOutputBus bus : mOutputBusses) bus.updateTexture(id);
    }
}
