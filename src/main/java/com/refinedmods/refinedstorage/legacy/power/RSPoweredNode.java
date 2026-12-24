package com.refinedmods.refinedstorage.legacy.power;

import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSNode;

import cofh.api.energy.IEnergyReceiver;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Optional;
import ic2.api.energy.event.EnergyTileLoadEvent;
import ic2.api.energy.event.EnergyTileUnloadEvent;
import ic2.api.energy.tile.IEnergySink;
import ic2.api.energy.tile.IEnergyTile;

/** Only controllers and placed portable grids can receive power. */
@Optional.InterfaceList({ @Optional.Interface(iface = "ic2.api.energy.tile.IEnergySink", modid = "IC2"),
    @Optional.Interface(iface = "cofh.api.energy.IEnergyReceiver", modid = "CoFHAPI|energy") })
public final class RSPoweredNode extends RSNode implements IEnergyReceiver, IEnergySink {

    private static final boolean HAS_IC2 = Loader.isModLoaded("IC2");
    private boolean ic2Registered;
    private boolean unloaded;
    private int lastLevel = -1;
    private int syncDelay;
    long clientCapacity;
    boolean clientRequired;

    public RSPoweredNode() {}

    public RSPoweredNode(String id) {
        super(id);
    }

    void tickPower() {
        if (worldObj == null || worldObj.isRemote || isInvalid()) return;
        // A dormant chunk may return with its original tile instances and no validate() callback.
        unloaded = false;
        long stored = RSEnergy.energy(this);
        boolean overflow = stored == RSEnergy.capacity(this) && data.hasKey(RSEnergy.FRACTION);
        if (energy != stored || overflow) {
            energy = stored;
            if (overflow) data.removeTag(RSEnergy.FRACTION);
            markDirty();
        }
        if (HAS_IC2 && !ic2Registered && canConnectEnergy(ForgeDirection.UNKNOWN) && RSEnergy.euRatio() > 0) {
            // IC2 queries sinks while servicing the event.
            ic2Registered = true;
            Industrial.load(this);
        }
        if (RSContent.isPortable(id)) {
            boolean ready = getStackInSlot(0) != null && (!RSEnergy.required() || stored > 0) && enabled();
            if (active != ready) {
                active = ready;
                sync();
            }
            return;
        }
        if (syncDelay > 0) syncDelay--;
        if (syncDelay == 0) {
            int level = RSEnergy.level(this);
            if (level != lastLevel) {
                lastLevel = level;
                syncDelay = 20;
                sync();
            }
        }
    }

    void unloadPower() {
        // A neighbouring conduit may still cache this tile until its next update.
        unloaded = true;
        if (!ic2Registered) return;
        ic2Registered = false;
        Industrial.unload(this);
    }

    @Override
    public boolean canConnectEnergy(ForgeDirection side) {
        long capacity = RSEnergy.capacity(this);
        return !unloaded && !isInvalid() && RSEnergy.required() && capacity > 0 && capacity != Long.MAX_VALUE;
    }

    @Override
    public int getMaxEnergyStored(ForgeDirection side) {
        return canConnectEnergy(side) ? (int) RSEnergy.capacity(this) : 0;
    }

    @Override
    public int getEnergyStored(ForgeDirection side) {
        return canConnectEnergy(side) ? (int) RSEnergy.energy(this) : 0;
    }

    @Override
    public int receiveEnergy(ForgeDirection side, int amount, boolean simulate) {
        if (!canConnectEnergy(side) || (!simulate && (worldObj == null || worldObj.isRemote))) return 0;
        long stored = RSEnergy.energy(this);
        int accepted = PowerConversion.receiveRF(amount, stored + RSEnergy.remainder(data), RSEnergy.capacity(this));
        if (accepted > 0 && !simulate) {
            energy = stored + accepted;
            markDirty();
        }
        return accepted;
    }

    @Override
    public boolean acceptsEnergyFrom(TileEntity source, ForgeDirection side) {
        // GT5U builds its cable graph at placement, before the first tick posts our IC2 load event.
        // Demand and actual injection stay disabled until registration completes.
        return canConnectEnergy(side) && RSEnergy.euRatio() > 0;
    }

    @Override
    public int getSinkTier() {
        // IC2 Grid assigns dynamic sinks the tier of the highest connected source.
        return Integer.MAX_VALUE;
    }

    @Override
    public double getDemandedEnergy() {
        if (!ic2Registered || !canConnectEnergy(ForgeDirection.UNKNOWN)) return 0;
        return PowerConversion
            .eu(RSEnergy.capacity(this) - RSEnergy.energy(this) - RSEnergy.remainder(data), RSEnergy.euRatio());
    }

    @Override
    public double injectEnergy(ForgeDirection side, double amount, double voltage) {
        if (!ic2Registered || worldObj == null || worldObj.isRemote || !canConnectEnergy(side)) {
            return amount;
        }
        PowerConversion.Transfer transfer = PowerConversion.packet(
            amount,
            RSEnergy.energy(this) + RSEnergy.remainder(data),
            RSEnergy.capacity(this),
            RSEnergy.euRatio());
        if (transfer.accepted() <= 0) return amount;
        energy = (long) transfer.stored();
        RSEnergy.setRemainder(data, transfer.stored() - energy);
        markDirty();
        return transfer.remainder(amount);
    }

    /** Keep IC2-specific descriptors out of the tile class when loading without IC2. */
    private static final class Industrial {

        static void load(TileEntity tile) {
            MinecraftForge.EVENT_BUS.post(new EnergyTileLoadEvent((IEnergyTile) tile));
        }

        static void unload(TileEntity tile) {
            MinecraftForge.EVENT_BUS.post(new EnergyTileUnloadEvent((IEnergyTile) tile));
        }
    }
}
