/* SPDX-License-Identifier: MIT */

package li.cil.oc2.energy;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import cofh.api.energy.IEnergyHandler;
import cpw.mods.fml.common.Optional;
import ic2.api.energy.tile.IEnergySink;
import li.cil.oc2.block.DeviceTile;

/** Ender IO checks the combined handler before provider and receiver. Only chargers actually allow extraction. */
@Optional.InterfaceList({ @Optional.Interface(iface = "cofh.api.energy.IEnergyHandler", modid = Energy.RF_API),
    @Optional.Interface(iface = "ic2.api.energy.tile.IEnergySink", modid = PowerAdapters.IC2_MOD) })
public abstract class EnergyTile extends TileEntity implements IEnergyHandler, IEnergySink {

    private static final String FRACTION_KEY = "oc2:inputFraction";

    private boolean registered;
    private boolean suspended;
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
        if (worldObj == null || worldObj.isRemote || isInvalid()) return;
        // A dormant chunk may rejoin the tick list without another validate / readFromNBT.
        suspended = false;
        if (!PowerAdapters.hasIndustrialPower()) return;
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

    private void suspend() {
        // Forge does not necessarily invalidate a tile on chunk unload. Cached RF receivers must stop too.
        suspended = true;
        if (charger != null) charger.reset();
        leaveGrid();
    }

    @Override
    public void validate() {
        super.validate();
        suspended = false;
    }

    @Override
    public void invalidate() {
        suspend();
        super.invalidate();
    }

    @Override
    public void onChunkUnload() {
        suspend();
        super.onChunkUnload();
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        if (charger != null) charger.reset();
        if (tag.hasKey(FRACTION_KEY) || input != null) {
            input = new IndustrialInput(tag.hasKey(FRACTION_KEY, 6) ? tag.getDouble(FRACTION_KEY) : 0);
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
        return !suspended && !isInvalid() && Energy.inputEnabled(this);
    }

    @Override
    public int receiveEnergy(ForgeDirection from, int maxReceive, boolean simulate) {
        if (maxReceive <= 0 || !canConnectEnergy(from)) return 0;
        if (!simulate && (worldObj == null || worldObj.isRemote)) return 0;
        return receiveEnergy(maxReceive, simulate);
    }

    public final boolean canExtractEnergy() {
        return canConnectEnergy(ForgeDirection.UNKNOWN) && this instanceof DeviceTile device
            && "charger".equals(device.kind())
            && PowerAdapters.chargerOutputEnabled();
    }

    @Override
    public final int extractEnergy(ForgeDirection from, int maxExtract, boolean simulate) {
        if (maxExtract <= 0 || !canExtractEnergy() || (charger != null && charger.transferring())) return 0;
        if (!simulate && (worldObj == null || worldObj.isRemote)) return 0;
        int offered = Math.min(maxExtract, energy());
        return offered > 0 && consumeEnergy(offered, simulate) ? offered : 0;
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
        // GT may build its cable graph before the first tick posts the IC2 load event.
        // Advertise the connection then, but still gate actual demand and injection on registration.
        return canConnectEnergy(direction) && PowerAdapters.hasIndustrialPower() && PowerAdapters.euToRf() > 0;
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
