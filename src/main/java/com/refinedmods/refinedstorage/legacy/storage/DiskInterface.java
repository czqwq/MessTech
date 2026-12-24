package com.refinedmods.refinedstorage.legacy.storage;

import java.util.Iterator;
import java.util.function.BooleanSupplier;

import net.minecraft.item.ItemStack;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.Storage;
import com.refinedmods.refinedstorage.api.storage.TransferHelper;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;

/** StorageTransferNetworkNode and AbstractDiskInterfaceBlockEntity, adapted to a Forge sided inventory. */
final class DiskInterface {

    static final int INPUTS = 3;
    private static final Actor ACTOR = () -> "Disk Interface";

    private DiskInterface() {}

    static void tick(RSNode node, DiskMount mount) {
        // UpgradeContainer.ThrottledNetworkNodeTicker. Stagger machines to avoid synchronizing every interface.
        int interval = Math.max(1, 9 - node.upgrades("speed_upgrade") * 2);
        if ((node.getWorldObj()
            .getTotalWorldTime() + node.xCoord
            + node.yCoord
            + node.zCoord) % interval != 0) return;
        for (int slot = 0; slot < INPUTS; slot++) {
            ItemStack stack = node.getStackInSlot(slot);
            if (stack == null || !mount.present(slot)) continue;
            Result result = mount.transfer(slot);
            if (node.isInvalid() || !mount.present(slot) || !node.online()) return;
            if (result == Result.COMPLETE) {
                moveToOutput(node, slot, stack);
                return;
            }
            if (result == Result.PARTIAL) return;
        }
    }

    static Result transfer(RSNode node, StorageDisk disk, Storage network) {
        return transfer(node, disk, network, () -> !node.isInvalid());
    }

    static Result transfer(RSNode node, StorageDisk disk, Storage network, BooleanSupplier connected) {
        if (!disk.inUse()) return Result.BLOCKED;
        boolean stack = node.upgrades("stack_upgrade") > 0;
        // Upstream StorageTypes uses 1/64 items or 1/16 buckets per operation.
        int quota = disk.fluid ? (stack ? 16000 : 1000) : (stack ? 64 : 1);
        if (node.config.getInteger("mode") != 1) return export(node, disk, network, quota, connected);
        if (disk.getStored() == disk.getCapacity()) return Result.COMPLETE;
        long left = quota;
        boolean complete = true;
        for (ResourceAmount entry : network.getAll()) {
            if (!(entry.resource() instanceof RSKey key) || key.isFluid() != disk.fluid || !node.matches(key)) continue;
            if (left == 0) return Result.PARTIAL;
            // The exclusive lease prevents capacity from changing between simulation and execution.
            long moved = TransferHelper.transfer(key, Math.min(left, entry.amount()), ACTOR, network, disk, null);
            left -= moved;
            if (moved < entry.amount()) complete = false;
            if (disk.getStored() == disk.getCapacity()) return Result.COMPLETE;
            if (!connected.getAsBoolean()) return Result.BLOCKED;
        }
        if (complete) return Result.COMPLETE;
        return left == quota ? Result.BLOCKED : Result.PARTIAL;
    }

    private static Result export(RSNode node, StorageDisk disk, Storage network, int quota, BooleanSupplier connected) {
        long left = quota;
        boolean complete = true;
        Iterator<ResourceKey> keys = disk.exportKeys();
        while (keys.hasNext()) {
            RSKey key = (RSKey) keys.next();
            long amount = disk.amount(key);
            if (amount == 0) {
                keys.remove();
                continue;
            }
            if (!node.matches(key)) continue;
            if (left == 0) return Result.PARTIAL;
            long moved = disk.exportTo(key, Math.min(left, amount), ACTOR, network);
            if (moved == amount) keys.remove();
            else complete = false;
            left -= moved;
            if (!connected.getAsBoolean()) return Result.BLOCKED;
        }
        if (complete) return Result.COMPLETE;
        return left == quota ? Result.BLOCKED : Result.PARTIAL;
    }

    private static void moveToOutput(RSNode node, int slot, ItemStack stack) {
        for (int i = INPUTS; i < INPUTS * 2; i++) {
            if (node.getStackInSlot(i) != null) continue;
            node.setInventorySlotContents(slot, null);
            node.setInventorySlotContents(i, stack);
            return;
        }
    }

    enum Result {
        BLOCKED,
        PARTIAL,
        COMPLETE
    }
}
