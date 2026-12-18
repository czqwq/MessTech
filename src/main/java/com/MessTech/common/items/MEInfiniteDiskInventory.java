package com.MessTech.common.items;

import java.math.BigInteger;
import java.util.Optional;
import java.util.function.Predicate;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import appeng.api.config.Actionable;
import appeng.api.config.FuzzyMode;
import appeng.api.implementations.items.IStorageCell;
import appeng.api.implementations.tiles.IChestOrDrive;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.ICellInventory;
import appeng.api.storage.ISaveProvider;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IAEStackType;
import appeng.api.storage.data.IItemList;
import appeng.items.contents.CellConfig;
import appeng.items.contents.CellUpgrades;
import appeng.tile.inventory.IAEStackInventory;

/** Common UUID-backed unbounded inventory behavior for the two AE stack channels. */
public final class MEInfiniteDiskInventory<S extends IAEStack<S>> implements ICellInventory<S> {

    private final ItemStack disk;
    private final ISaveProvider host;
    private final IAEStackType<S> type;

    @SuppressWarnings("unchecked")
    public MEInfiniteDiskInventory(ItemStack disk, MEInfiniteDisk.Kind kind, ISaveProvider host) {
        this.disk = disk;
        this.host = host;
        this.type = (IAEStackType<S>) kind.type;
        if (host instanceof IChestOrDrive && getUUID().isEmpty() && MEInfiniteDiskData.get() != null) {
            MTDiskSavedData.ensureUuid(disk);
            host.saveChanges(this);
        }
    }

    public String getUUID() {
        return MTDiskSavedData.uuid(disk);
    }

    private MTDiskContents<S> contents() {
        String id = getUUID();
        if (id.isEmpty()) return null;
        MEInfiniteDiskData data = MEInfiniteDiskData.get();
        if (data == null) return null;
        MTDiskContents<S> contents = data.open(id, type);
        contents.track(host, disk);
        return contents;
    }

    static boolean accepts(IAEStack<?> input) {
        return input != null && !(input instanceof IAEItemStack item && item.getItem() instanceof IStorageCell cell
            && !cell.storableInStorageCell());
    }

    @Override
    public S injectItems(S input, Actionable mode, BaseActionSource source) {
        if (input == null || input.getStackSize() <= 0 || !accepts(input)) return input;
        MEInfiniteDiskData data = MEInfiniteDiskData.get();
        if (data == null) return input;
        String id = getUUID();
        if (id.isEmpty()) {
            if (mode != Actionable.MODULATE) return null;
            id = MTDiskSavedData.ensureUuid(disk);
        }
        MTDiskContents<S> contents = data.open(id, type);
        contents.track(host, disk);
        if (!contents.canAccept(input)) return input;
        if (mode == Actionable.MODULATE) {
            contents.change(input, input.getStackSize(), host);
            if (host != null) host.saveChanges(this);
        }
        return null;
    }

    @Override
    public S extractItems(S request, Actionable mode, BaseActionSource source) {
        if (request == null || request.getStackSize() <= 0) return null;
        MTDiskContents<S> contents = contents();
        if (contents == null) return null;
        BigInteger stored = contents.count(request);
        if (stored.signum() == 0) return null;
        long amount = stored.min(BigInteger.valueOf(request.getStackSize()))
            .longValueExact();
        if (mode == Actionable.MODULATE) {
            contents.change(request, -amount, host);
            if (host != null) host.saveChanges(this);
        }
        return request.empty()
            .setStackSize(amount);
    }

    @Override
    public IItemList<S> getAvailableItems(IItemList<S> out, int iteration) {
        return getAvailableItems(out, iteration, Optional.empty());
    }

    @Override
    public IItemList<S> getAvailableItems(IItemList<S> out, int iteration, Optional<Predicate<S>> filter) {
        MTDiskContents<S> contents = contents();
        if (contents != null) contents.collect(out, filter.orElse(null));
        return out;
    }

    @Override
    public S getAvailableItem(S request, int iteration) {
        MTDiskContents<S> contents = contents();
        return contents == null ? null : contents.available(request);
    }

    @Override
    public ItemStack getItemStack() {
        return disk;
    }

    @Override
    public double getIdleDrain() {
        return 0;
    }

    @Override
    public FuzzyMode getFuzzyMode() {
        return FuzzyMode.IGNORE_ALL;
    }

    @Override
    public IAEStackType<?> getStackType() {
        return type;
    }

    @Override
    public IInventory getUpgradesInventory() {
        return new CellUpgrades(disk, 0);
    }

    @Override
    public int getBytesPerType() {
        return 0;
    }

    @Override
    public boolean canHoldNewItem() {
        return getRemainingItemTypes() > 0;
    }

    @Override
    public long getTotalBytes() {
        return 0;
    }

    @Override
    public long getFreeBytes() {
        return 0;
    }

    @Override
    public long getUsedBytes() {
        return 0;
    }

    @Override
    public long getTotalItemTypes() {
        return Integer.MAX_VALUE;
    }

    @Override
    public long getStoredItemCount() {
        MTDiskContents<S> contents = contents();
        return contents == null ? 0 : contents.storedCount();
    }

    @Override
    public long getStoredItemTypes() {
        MTDiskContents<S> contents = contents();
        return contents == null ? 0 : contents.storedTypes();
    }

    @Override
    public long getRemainingItemTypes() {
        return Math.max(0, getTotalItemTypes() - getStoredItemTypes());
    }

    @Override
    public long getRemainingItemCount() {
        return Long.MAX_VALUE;
    }

    @Override
    public long getRemainingItemsCountDist(S stack) {
        return Long.MAX_VALUE;
    }

    @Override
    public int getUnusedItemCount() {
        return Integer.MAX_VALUE;
    }

    @Override
    public int getStatusForCell() {
        MTDiskContents<S> contents = contents();
        return contents == null ? 1 : contents.status();
    }

    @Override
    public String getOreFilter() {
        return "";
    }

    @Override
    public IAEStackInventory getConfigAEInventory() {
        return new CellConfig(disk);
    }
}
