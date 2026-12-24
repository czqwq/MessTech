package com.refinedmods.refinedstorage.legacy.power;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;

import ic2.api.item.ElectricItem;
import ic2.api.item.IElectricItemManager;

/**
 * The IC2 default manager maintains a separate "charge" tag and rewrites item metadata. Keep one RF balance instead.
 */
final class IndustrialCharge implements IElectricItemManager {

    static final IndustrialCharge INSTANCE = new IndustrialCharge();

    private IndustrialCharge() {}

    private static double stored(ItemStack stack) {
        long stored = RSEnergy.energy(stack);
        return stored < PowerItem.capacity(stack) ? stored + RSEnergy.remainder(stack.getTagCompound()) : stored;
    }

    private static double bounded(ItemStack stack, double amount, int tier, boolean unlimited) {
        if (!PowerItem.accepts(stack) || !(stack.getItem() instanceof PowerItem item) || tier < item.getTier(stack)) {
            return 0;
        }
        return unlimited ? amount : Math.min(amount, item.getTransferLimit(stack));
    }

    private static double apply(ItemStack stack, PowerConversion.Transfer transfer, boolean simulate) {
        if (!simulate && transfer.accepted() > 0) {
            long whole = (long) transfer.stored();
            RSEnergy.write(stack, whole, transfer.stored() - whole);
        }
        return transfer.accepted();
    }

    @Override
    public double charge(ItemStack stack, double amount, int tier, boolean ignoreTransferLimit, boolean simulate) {
        double offer = bounded(stack, amount, tier, ignoreTransferLimit);
        if (!(offer > 0)) return 0;
        return apply(
            stack,
            PowerConversion.chargeItem(offer, stored(stack), PowerItem.capacity(stack), RSEnergy.euRatio()),
            simulate);
    }

    @Override
    public double discharge(ItemStack stack, double amount, int tier, boolean ignoreTransferLimit, boolean externally,
        boolean simulate) {
        if (externally) return 0;
        double request = bounded(stack, amount, tier, ignoreTransferLimit);
        if (!(request > 0)) return 0;
        return apply(stack, PowerConversion.discharge(request, stored(stack), RSEnergy.euRatio()), simulate);
    }

    @Override
    public double getCharge(ItemStack stack) {
        return PowerConversion.eu(stored(stack), RSEnergy.euRatio());
    }

    @Override
    public boolean canUse(ItemStack stack, double amount) {
        return amount >= 0 && Double.isFinite(amount)
            && stack != null
            && stack.stackSize == 1
            && (!RSEnergy.required() || PowerItem.capacity(stack) == Long.MAX_VALUE || amount <= getCharge(stack));
    }

    @Override
    public boolean use(ItemStack stack, double amount, EntityLivingBase user) {
        if (!canUse(stack, amount)) return false;
        if (!RSEnergy.required() || PowerItem.capacity(stack) == Long.MAX_VALUE) return true;
        return discharge(stack, amount, Integer.MAX_VALUE, true, false, false) == amount;
    }

    @Override
    public void chargeFromArmor(ItemStack stack, EntityLivingBase user) {
        if (user != null && PowerItem.accepts(stack) && ElectricItem.rawManager != null) {
            ElectricItem.rawManager.chargeFromArmor(stack, user);
        }
    }

    @Override
    public String getToolTip(ItemStack stack) {
        // The item's own tooltip displays the authoritative RF balance.
        return null;
    }
}
