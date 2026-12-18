package com.MessTech.common.items;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;

import appeng.api.implementations.tiles.IChestOrDrive;
import appeng.api.storage.ICellHandler;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.IMEInventoryHandler;
import appeng.api.storage.ISaveProvider;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEStackType;
import appeng.client.texture.ExtraBlockTextures;
import appeng.core.sync.GuiBridge;
import appeng.util.Platform;

/** Routes each infinite disk to its matching UUID-backed AE storage channel. */
public final class MEInfiniteDiskCellHandler implements ICellHandler {

    @Override
    public boolean isCell(ItemStack stack) {
        return stack != null && stack.getItem() instanceof MEInfiniteDisk;
    }

    @Override
    public IMEInventoryHandler<?> getCellInventory(ItemStack stack, ISaveProvider host, IAEStackType<?> type) {
        if (!(stack != null && stack.getItem() instanceof MEInfiniteDisk disk) || disk.getStackType() != type)
            return null;
        return disk.createCellInventory(stack, host);
    }

    @Override
    public IIcon getTopTexture_Light() {
        return ExtraBlockTextures.BlockMEChestItems_Light.getIcon();
    }

    @Override
    public IIcon getTopTexture_Medium() {
        return ExtraBlockTextures.BlockMEChestItems_Medium.getIcon();
    }

    @Override
    public IIcon getTopTexture_Dark() {
        return ExtraBlockTextures.BlockMEChestItems_Dark.getIcon();
    }

    @Override
    public void openChestGui(EntityPlayer player, IChestOrDrive chest, ICellHandler handler,
        IMEInventoryHandler inventory, ItemStack stack, StorageChannel channel) {
        Platform.openGUI(player, (net.minecraft.tileentity.TileEntity) chest, chest.getUp(), GuiBridge.GUI_ME);
    }

    @Override
    public int getStatusForCell(ItemStack stack, IMEInventory inventory) {
        if (inventory instanceof appeng.api.storage.ICellInventoryHandler<?>handler) {
            return handler.getCellInv()
                .getStatusForCell();
        }
        return inventory.getAvailableItems(
            inventory.getStackType()
                .createPrimitiveList(),
            appeng.util.IterationCounter.fetchNewId())
            .isEmpty() ? 1 : 2;
    }

    @Override
    public double cellIdleDrain(ItemStack stack, IMEInventory inventory) {
        return 0;
    }
}
