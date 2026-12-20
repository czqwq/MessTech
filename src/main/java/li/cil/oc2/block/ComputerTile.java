/* SPDX-License-Identifier: MIT */

package li.cil.oc2.block;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import li.cil.oc2.MachineHost;
import li.cil.oc2.MachineState;
import li.cil.oc2.OC2;
import li.cil.oc2.integration.oc.OCEnvironment;

public final class ComputerTile extends OCEnvironment implements MachineHost {

    private final MachineState state = new MachineState(this);

    @Override
    public String kind() {
        return "computer";
    }

    @Override
    public MachineState state() {
        return state;
    }

    @Override
    public World world() {
        return worldObj;
    }

    @Override
    public int x() {
        return xCoord;
    }

    @Override
    public int y() {
        return yCoord;
    }

    @Override
    public int z() {
        return zCoord;
    }

    @Override
    public boolean robot() {
        return false;
    }

    @Override
    public void changed() {
        markDirty();
    }

    @Override
    public int energy() {
        return state.energy();
    }

    @Override
    public int energyCapacity() {
        return state.energyCapacity();
    }

    @Override
    public int receiveEnergy(int amount, boolean simulate) {
        return state.receiveEnergy(amount, simulate);
    }

    @Override
    public boolean consumeEnergy(int amount, boolean simulate) {
        return state.consumeEnergy(amount, simulate);
    }

    @Override
    public void updateEntity() {
        // The native OC environment must exist before the first enumeration of devices.
        super.updateEntity();
        if (worldObj == null || isInvalid()) return;
        if (worldObj.isRemote) {
            OC2.PROXY.tickComputer(this);
            return;
        }
        state.tick();
        String error = machine().error();
        if (!data().getString("oc2Error")
            .equals(error)) {
            if (error.isEmpty()) data().removeTag("oc2Error");
            else data().setString("oc2Error", error);
            sync();
        }
        setActive(machine().isRunning());
        // VM state changes even during a read-only guest workload and with energy disabled.
        if (active() && worldObj.getTotalWorldTime() % 20L == 0) markDirty();
    }

    @Override
    protected void placed(EntityPlayer player, ItemStack stack) {
        super.placed(player, stack);
        if (stack.hasTagCompound()) state.readPortable(stack.getTagCompound());
    }

    @Override
    protected void writePortable(NBTTagCompound tag) {
        state.writePortable(tag);
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        state.read(tag.getCompoundTag("Machine"));
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        NBTTagCompound machine = new NBTTagCompound();
        state.write(machine);
        tag.setTag("Machine", machine);
    }

    @Override
    public void invalidate() {
        if (worldObj != null && !worldObj.isRemote) state.dispose();
        super.invalidate();
    }

    @Override
    public void onChunkUnload() {
        if (worldObj != null && !worldObj.isRemote) state.dispose();
        super.onChunkUnload();
    }
}
