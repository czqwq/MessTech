package com.appliedbotania.ae2;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;

import com.appliedbotania.item.ItemManaStorageCell;

import appeng.api.config.Actionable;
import appeng.api.implementations.tiles.IChestOrDrive;
import appeng.api.networking.security.MachineSource;
import appeng.api.storage.ICellHandler;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.IMEInventoryHandler;
import appeng.api.storage.ISaveProvider;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEStackType;
import appeng.client.texture.ExtraBlockTextures;
import appeng.core.sync.GuiBridge;
import appeng.me.GridAccessException;
import appeng.me.storage.MEInventoryHandler;
import appeng.tile.storage.TileDrive;
import appeng.util.Platform;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

public final class ManaCellHandler implements ICellHandler {

    private final Set<TileDrive> drives = Collections.newSetFromMap(new WeakHashMap<>());

    public boolean isCell(ItemStack stack) {
        return stack != null && stack.getItem() instanceof ItemManaStorageCell;
    }

    public IMEInventoryHandler getCellInventory(ItemStack stack, ISaveProvider host, IAEStackType<?> type) {
        if (!isCell(stack) || type != ManaStorageChannel.INSTANCE) return null;
        if (host instanceof TileDrive drive && Platform.isServer()) drives.add(drive);
        return new ManaCellInventory(stack, host);
    }

    public IMEInventoryHandler getCellInventory(ItemStack stack, ISaveProvider host, StorageChannel channel) {
        if (!isCell(stack) || channel != null) return null;
        return new ManaCellInventory(stack, host);
    }

    public IIcon getTopTexture_Light() {
        return ExtraBlockTextures.BlockMEChestItems_Light.getIcon();
    }

    public IIcon getTopTexture_Medium() {
        return ExtraBlockTextures.BlockMEChestItems_Medium.getIcon();
    }

    public IIcon getTopTexture_Dark() {
        return ExtraBlockTextures.BlockMEChestItems_Dark.getIcon();
    }

    public void openChestGui(EntityPlayer player, IChestOrDrive chest, ICellHandler handler,
        IMEInventoryHandler inventory, ItemStack stack, StorageChannel channel) {
        Platform.openGUI(player, (net.minecraft.tileentity.TileEntity) chest, chest.getUp(), GuiBridge.GUI_ME);
    }

    public int getStatusForCell(ItemStack stack, IMEInventory inventory) {
        ItemManaStorageCell cell = (ItemManaStorageCell) stack.getItem();
        long stored = cell.stored(stack);
        return stored == 0 ? 1 : stored == cell.capacity ? 4 : 2;
    }

    public double cellIdleDrain(ItemStack stack, IMEInventory inventory) {
        return ((ItemManaStorageCell) stack.getItem()).drain;
    }

    private int ticks;

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ++ticks % 20 != 0) return;
        for (TileDrive drive : drives.toArray(new TileDrive[0])) {
            if (drive == null || drive.isInvalid() || drive.getWorldObj() == null) {
                drives.remove(drive);
                continue;
            }
            if (!drive.getProxy()
                .isActive()) continue;
            try {
                var storage = drive.getProxy()
                    .getStorage();
                MachineSource source = new MachineSource(drive);
                for (var handler : drive.getCellArray(ManaStorageChannel.INSTANCE)) {
                    if (!(handler instanceof MEInventoryHandler wrapper)
                        || !(wrapper.getInternal() instanceof ManaCellInventory inv)) continue;
                    int rate = inv.generationRate();
                    if (rate <= 0) continue;
                    ManaStack left = (ManaStack) handler.injectItems(new ManaStack(rate), Actionable.MODULATE, source);
                    long delta = rate - (left == null ? 0 : left.getStackSize());
                    if (delta > 0) storage.postAlterationOfStoredItems(
                        ManaStorageChannel.INSTANCE,
                        Collections.singletonList(new ManaStack(delta)),
                        source);
                }
            } catch (GridAccessException disconnected) {
                // The node was detached while the drive cache was being rebuilt.
            }
        }
    }
}
