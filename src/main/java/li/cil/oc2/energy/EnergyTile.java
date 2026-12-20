/* SPDX-License-Identifier: MIT */

package li.cil.oc2.energy;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import cofh.api.energy.IEnergyReceiver;
import cpw.mods.fml.common.Optional;
import ic2.api.energy.tile.IEnergySink;
import li.cil.oc2.Config;

/** Input adapters for the block's own authoritative energy buffer. No auxiliary full-size EU buffer. */
@Optional.InterfaceList({ @Optional.Interface(iface = "cofh.api.energy.IEnergyReceiver", modid = PowerAdapters.RF_API),
    @Optional.Interface(iface = "ic2.api.energy.tile.IEnergySink", modid = PowerAdapters.IC2_MOD) })
public abstract class EnergyTile extends TileEntity implements IEnergyReceiver, IEnergySink {

    private static final String FRACTION_KEY = "oc2:inputFraction";

    private boolean registered;
    private IndustrialInput input;
    private Charger charger;

    public abstract int energy();

    public abstract int energyCapacity();

    public abstract int receiveEnergy(int amount, boolean simulate);

    public abstract boolean consumeEnergy(int amount, boolean simulate);

    final Charger charger() {
        if (charger == null) charger = new Charger();
        return charger;
    }

    @Override
    public void updateEntity() {
        super.updateEntity();
        if (worldObj == null || worldObj.isRemote || !PowerAdapters.HAS_IC2) return;
        boolean enabled = canConnectEnergy(ForgeDirection.UNKNOWN) && PowerAdapters.euToRf() > 0;
        if (enabled == registered) return;
        if (enabled) {
            if (input == null) input = new IndustrialInput(0);
            registered = true;
            PowerAdapters.Industrial.load(this);
        } else {
            leaveGrid();
        }
    }

    private void leaveGrid() {
        if (!registered) return;
        registered = false;
        PowerAdapters.Industrial.unload(this);
    }

    @Override
    public void invalidate() {
        leaveGrid();
        super.invalidate();
    }

    @Override
    public void onChunkUnload() {
        leaveGrid();
        super.onChunkUnload();
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        if (tag.hasKey(FRACTION_KEY) || input != null) {
            input = new IndustrialInput(tag.getDouble(FRACTION_KEY));
        }
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        if (input != null && input.fraction() > 0) tag.setDouble(FRACTION_KEY, input.fraction());
        else tag.removeTag(FRACTION_KEY);
    }

    @Override
    public boolean canConnectEnergy(ForgeDirection from) {
        return Config.useEnergy && !isInvalid() && energyCapacity() > 0;
    }

    @Override
    public int receiveEnergy(ForgeDirection from, int maxReceive, boolean simulate) {
        if (maxReceive <= 0 || !canConnectEnergy(from)) return 0;
        if (!simulate && (worldObj == null || worldObj.isRemote)) return 0;
        return receiveEnergy(maxReceive, simulate);
    }

    @Override
    public int getEnergyStored(ForgeDirection from) {
        return canConnectEnergy(from) ? energy() : 0;
    }

    @Override
    public int getMaxEnergyStored(ForgeDirection from) {
        return canConnectEnergy(from) ? energyCapacity() : 0;
    }

    @Override
    public boolean acceptsEnergyFrom(TileEntity emitter, ForgeDirection direction) {
        return registered && canConnectEnergy(direction);
    }

    @Override
    public int getSinkTier() {
        // As in the original OC IC2 adapter, accept any packet voltage and limit conversion by free space.
        return Integer.MAX_VALUE;
    }

    @Override
    public double getDemandedEnergy() {
        if (!registered || !canConnectEnergy(ForgeDirection.UNKNOWN)) return 0;
        return input.demand(energyCapacity() - energy(), PowerAdapters.euToRf());
    }

    @Override
    public double injectEnergy(ForgeDirection direction, double amount, double voltage) {
        if (!registered || worldObj == null || worldObj.isRemote || !canConnectEnergy(direction)) return amount;
        double before = input.fraction();
        double unused = input
            .inject(amount, energyCapacity() - energy(), PowerAdapters.euToRf(), rf -> receiveEnergy(rf, false));
        if (before != input.fraction()) markDirty();
        return unused;
    }
}
