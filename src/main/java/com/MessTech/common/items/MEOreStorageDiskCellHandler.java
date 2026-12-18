package com.MessTech.common.items;

import net.minecraft.item.ItemStack;

import appeng.api.storage.IMEInventory;
import appeng.api.storage.IMEInventoryHandler;
import appeng.api.storage.ISaveProvider;
import appeng.api.storage.data.IAEStackType;
import appeng.core.features.registries.entries.BasicCellHandler;
import appeng.util.item.AEItemStackType;

/** Use AE2's item chest textures and GUI, with a world-backed inventory. */
public final class MEOreStorageDiskCellHandler extends BasicCellHandler {

    @Override
    public boolean isCell(ItemStack stack) {
        return stack != null && stack.getItem() instanceof MEOreStorageDisk
            && stack.getItemDamage() >= 0
            && stack.getItemDamage() < MEOreStorageDisk.TYPE_COUNT;
    }

    @Override
    public IMEInventoryHandler<?> getCellInventory(ItemStack stack, ISaveProvider host, IAEStackType<?> type) {
        if (!isCell(stack) || type != AEItemStackType.ITEM_STACK_TYPE) return null;
        return new MEOreStorageDiskInventory(stack, host);
    }

    @Override
    public int getStatusForCell(ItemStack stack, IMEInventory inventory) {
        return inventory instanceof MEOreStorageDiskInventory disk ? disk.status() : 0;
    }

    @Override
    public double cellIdleDrain(ItemStack stack, IMEInventory inventory) {
        return 0;
    }
}
