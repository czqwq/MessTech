package com.refinedmods.refinedstorage.legacy.storage;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.Storage;
import com.refinedmods.refinedstorage.api.storage.TransferHelper;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;

/** StorageTransferNetworkNode and AbstractDiskInterfaceBlockEntity, adapted to a Forge sided inventory. */
final class DiskInterface {

    private static final int INPUTS = 3;
    private static final Actor ACTOR = () -> "Disk Interface";

    private DiskInterface() {}

    static void tick(RSNode node) {
        // UpgradeContainer.ThrottledNetworkNodeTicker. Stagger machines to avoid synchronizing every interface.
        int interval = Math.max(1, 9 - node.upgrades("speed_upgrade") * 2);
        if ((node.getWorldObj()
            .getTotalWorldTime() + node.xCoord
            + node.yCoord
            + node.zCoord) % interval != 0) return;
        for (int slot = 0; slot < INPUTS; slot++) {
            ItemStack stack = node.getStackInSlot(slot);
            String kind = RSContent.id(stack);
            if (stack == null || stack.stackSize != 1 || !RSContent.isDisk(kind)) continue;
            RSStorageData repository = RSStorageData.get(node.getWorldObj());
            if (repository == null) return;
            NBTTagCompound reference = RSStorage.tag(stack);
            boolean fresh = !reference.hasKey(RSStorageData.REFERENCE);
            StorageDisk disk = repository.resolve(reference, kind);
            if (disk == null || !disk.acquire()) continue;
            Result result;
            try {
                result = transfer(node, disk, node.network.storage());
            } finally {
                disk.release();
                RSStorage.updateHint(node, reference, disk, fresh);
            }
            if (node.isInvalid() || node.getStackInSlot(slot) != stack || !node.online()) return;
            if (result == Result.COMPLETE) {
                moveToOutput(node, slot, stack);
                return;
            }
            if (result == Result.PARTIAL) return;
        }
    }

    static Result transfer(RSNode node, StorageDisk disk, Storage network) {
        boolean intoNetwork = node.config.getInteger("mode") != 1;
        if (!intoNetwork && disk.getStored() == disk.getCapacity()) return Result.COMPLETE;
        Storage source = intoNetwork ? disk : network;
        Storage destination = intoNetwork ? network : disk;
        boolean stack = node.upgrades("stack_upgrade") > 0;
        // Upstream StorageTypes uses 1/64 items or 1/16 buckets per operation.
        int quota = disk.fluid ? (stack ? 16000 : 1000) : (stack ? 64 : 1);
        long left = quota;
        boolean complete = true;
        for (ResourceAmount entry : source.getAll()) {
            if (!(entry.resource() instanceof RSKey key) || key.isFluid() != disk.fluid || !node.matches(key)) continue;
            if (left == 0) return Result.PARTIAL;
            // The disk is exclusively held. On disk -> network the source can always reaccept any shortfall.
            // In reverse, the destination cannot lose capacity between simulation and execution.
            long moved = TransferHelper
                .transfer(key, Math.min(left, entry.amount()), ACTOR, source, destination, intoNetwork ? disk : null);
            left -= moved;
            if (moved < entry.amount()) complete = false;
            if (!intoNetwork && disk.getStored() == disk.getCapacity()) return Result.COMPLETE;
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
