package com.refinedmods.refinedstorage.legacy.power;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.refinedmods.refinedstorage.legacy.RSContent;

import cofh.api.energy.IEnergyContainerItem;
import cpw.mods.fml.common.Optional;
import ic2.api.item.IElectricItemManager;
import ic2.api.item.ISpecialElectricItem;

/** Both handheld items and inventory forms of placed energy sinks implement these input-only ports. */
@Optional.InterfaceList({
    @Optional.Interface(iface = "ic2.api.item.ISpecialElectricItem", modid = "IC2"),
    @Optional.Interface(iface = "cofh.api.energy.IEnergyContainerItem", modid = "CoFHAPI|energy") })
interface PowerItem extends IEnergyContainerItem, ISpecialElectricItem {

    static long capacity(ItemStack stack) {
        return RSEnergy.capacity(RSContent.id(stack));
    }

    static boolean accepts(ItemStack stack) {
        if (stack == null || stack.stackSize != 1 || !RSEnergy.required()) return false;
        long capacity = capacity(stack);
        return capacity > 0 && capacity < Long.MAX_VALUE;
    }

    @Override
    default int receiveEnergy(ItemStack stack, int amount, boolean simulate) {
        if (!accepts(stack)) return 0;
        long energy = RSEnergy.energy(stack);
        double fraction = RSEnergy.remainder(stack.getTagCompound());
        int accepted = PowerConversion.receiveRF(amount, energy + fraction, capacity(stack));
        if (accepted > 0 && !simulate) RSEnergy.write(stack, energy + accepted, fraction);
        return accepted;
    }

    @Override
    default int extractEnergy(ItemStack stack, int amount, boolean simulate) {
        return 0;
    }

    @Override
    default int getEnergyStored(ItemStack stack) {
        return (int) Math.min(Integer.MAX_VALUE, RSEnergy.energy(stack));
    }

    @Override
    default int getMaxEnergyStored(ItemStack stack) {
        return (int) Math.min(Integer.MAX_VALUE, capacity(stack));
    }

    @Override
    default boolean canProvideEnergy(ItemStack stack) {
        return false;
    }

    @Override
    default Item getChargedItem(ItemStack stack) {
        return stack.getItem();
    }

    @Override
    default Item getEmptyItem(ItemStack stack) {
        return stack.getItem();
    }

    @Override
    default double getMaxCharge(ItemStack stack) {
        return PowerConversion.eu(capacity(stack), RSEnergy.euRatio());
    }

    @Override
    default int getTier(ItemStack stack) {
        return 1;
    }

    @Override
    default double getTransferLimit(ItemStack stack) {
        return 32;
    }

    @Override
    @Optional.Method(modid = "IC2")
    default IElectricItemManager getManager(ItemStack stack) {
        return IndustrialCharge.INSTANCE;
    }
}
