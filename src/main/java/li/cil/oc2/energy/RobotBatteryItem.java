/* SPDX-License-Identifier: MIT */

package li.cil.oc2.energy;

import net.minecraft.item.ItemStack;

import cofh.api.energy.IEnergyContainerItem;
import cpw.mods.fml.common.Optional;
import li.cil.oc2.Config;
import li.cil.oc2.item.HardwareItem;
import li.cil.oc2.robot.RobotEntity;

/** Only the portable robot is a battery. Its normal inventory serializer owns the single RF balance. */
@Optional.Interface(iface = "cofh.api.energy.IEnergyContainerItem", modid = Energy.RF_API)
public final class RobotBatteryItem extends HardwareItem implements IEnergyContainerItem {

    public RobotBatteryItem() {
        super("robot");
    }

    private boolean accepts(ItemStack stack) {
        return stack != null && stack.getItem() == this && stack.stackSize == 1 && Config.robotsUseEnergy();
    }

    @Override
    public int receiveEnergy(ItemStack stack, int maxReceive, boolean simulate) {
        // chargeItem validates the Robot / Energy tags and the size of the updated NBT before it commits.
        return accepts(stack) && maxReceive > 0 ? RobotEntity.chargeItem(stack, maxReceive, simulate) : 0;
    }

    @Override
    public int extractEnergy(ItemStack stack, int maxExtract, boolean simulate) {
        return 0;
    }

    @Override
    public int getEnergyStored(ItemStack stack) {
        return accepts(stack) ? RobotEntity.itemEnergy(stack) : 0;
    }

    @Override
    public int getMaxEnergyStored(ItemStack stack) {
        return accepts(stack) ? Config.robotEnergyStorage : 0;
    }
}
