package com.MessTech.common.items;

import java.math.BigInteger;
import java.util.Optional;
import java.util.function.Predicate;

import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import appeng.api.config.AccessRestriction;
import appeng.api.config.Actionable;
import appeng.api.implementations.items.IStorageCell;
import appeng.api.implementations.tiles.IChestOrDrive;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.IMEInventoryHandler;
import appeng.api.storage.ISaveProvider;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStackType;
import appeng.api.storage.data.IItemList;
import appeng.util.item.AEItemStackType;

/** Persistent, ore-dictionary-filtered inventory for a single UUID-backed disk. */
public final class MEOreStorageDiskInventory implements IMEInventoryHandler<IAEItemStack> {

    private final ItemStack disk;
    private final ISaveProvider host;

    MEOreStorageDiskInventory(ItemStack disk, ISaveProvider host) {
        this.disk = disk;
        this.host = host;
        if (host instanceof IChestOrDrive && MTDiskSavedData.uuid(disk)
            .isEmpty() && MEOreDiskSavedData.get() != null) {
            MTDiskSavedData.ensureUuid(disk);
            host.saveChanges(this);
        }
    }

    private MTDiskContents<IAEItemStack> contents() {
        String id = MTDiskSavedData.uuid(disk);
        if (id.isEmpty()) return null;
        MEOreDiskSavedData data = MEOreDiskSavedData.get();
        if (data == null) return null;
        MTDiskContents<IAEItemStack> contents = data.open(id);
        contents.track(host, disk);
        return contents;
    }

    int status() {
        MTDiskContents<IAEItemStack> contents = contents();
        return contents == null ? 1 : contents.status();
    }

    static boolean accepts(ItemStack disk, IAEItemStack stack) {
        if (stack == null || stack.getItem() instanceof IStorageCell) return false;
        int meta = disk.getItemDamage();
        for (int id : OreDictionary.getOreIDs(stack.getItemStack())) {
            if (MEOreStorageDisk.allows(meta, OreDictionary.getOreName(id))) return true;
        }
        return false;
    }

    @Override
    public IAEItemStack injectItems(IAEItemStack input, Actionable mode, BaseActionSource source) {
        if (input == null || input.getStackSize() <= 0 || !accepts(disk, input)) return input;
        MEOreDiskSavedData data = MEOreDiskSavedData.get();
        if (data == null) return input;
        String id = MTDiskSavedData.uuid(disk);
        // The IO port supplies no host. Probes and simulated writes must leave a blank cell untouched.
        if (id.isEmpty()) {
            if (mode != Actionable.MODULATE) return null;
            id = MTDiskSavedData.ensureUuid(disk);
        }
        MTDiskContents<IAEItemStack> contents = data.open(id);
        contents.track(host, disk);
        if (!contents.canAccept(input)) return input;
        if (mode == Actionable.MODULATE) {
            contents.change(input, input.getStackSize(), host);
            if (host != null) host.saveChanges(this);
        }
        return null;
    }

    @Override
    public IAEItemStack extractItems(IAEItemStack request, Actionable mode, BaseActionSource source) {
        if (request == null || request.getStackSize() <= 0) return null;
        MTDiskContents<IAEItemStack> contents = contents();
        if (contents == null) return null;
        BigInteger stored = contents.count(request);
        if (stored.signum() == 0) return null;
        BigInteger amount = stored.min(BigInteger.valueOf(request.getStackSize()));
        if (mode == Actionable.MODULATE) {
            contents.change(request, -amount.longValueExact(), host);
            if (host != null) host.saveChanges(this);
        }
        return request.empty()
            .setStackSize(amount.longValueExact());
    }

    @Override
    public IItemList<IAEItemStack> getAvailableItems(IItemList<IAEItemStack> out, int iteration) {
        return getAvailableItems(out, iteration, Optional.empty());
    }

    @Override
    public IItemList<IAEItemStack> getAvailableItems(IItemList<IAEItemStack> out, int iteration,
        Optional<Predicate<IAEItemStack>> filter) {
        MTDiskContents<IAEItemStack> contents = contents();
        if (contents != null) contents.collect(out, filter.orElse(null));
        return out;
    }

    @Override
    public IAEItemStack getAvailableItem(IAEItemStack request, int iteration) {
        MTDiskContents<IAEItemStack> contents = contents();
        return contents == null ? null : contents.available(request);
    }

    @Override
    public AccessRestriction getAccess() {
        return AccessRestriction.READ_WRITE;
    }

    @Override
    public boolean isPrioritized(IAEItemStack input) {
        return canAccept(input);
    }

    @Override
    public boolean canAccept(IAEItemStack input) {
        if (!accepts(disk, input)) return false;
        MTDiskContents<IAEItemStack> contents = contents();
        return contents == null || contents.canAccept(input);
    }

    @Override
    public int getPriority() {
        return 0;
    }

    @Override
    public int getSlot() {
        return 0;
    }

    @Override
    public boolean validForPass(int pass) {
        return true;
    }

    @Override
    public IAEStackType<?> getStackType() {
        return AEItemStackType.ITEM_STACK_TYPE;
    }

    @Override
    @Deprecated
    public StorageChannel getChannel() {
        return StorageChannel.ITEMS;
    }
}
