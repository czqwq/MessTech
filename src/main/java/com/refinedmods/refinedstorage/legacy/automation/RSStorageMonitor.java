package com.refinedmods.refinedstorage.legacy.automation;

import static net.minecraftforge.fluids.FluidContainerRegistry.BUCKET_VOLUME;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.fluids.FluidStack;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.Storage;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSFluids;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.craft.RSCrafting;
import com.refinedmods.refinedstorage.legacy.menu.RSContainer;
import com.refinedmods.refinedstorage.legacy.menu.RSMenu;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;
import com.refinedmods.refinedstorage.legacy.storage.RSPlayerActor;

final class RSStorageMonitor {

    // One short-lived interaction per player, with neither player nor world retained by the value.
    private static final Map<EntityPlayer, Interaction> INTERACTIONS = new WeakHashMap<>();

    private record Interaction(WeakReference<RSNode> monitor, RSKey item, long expires) {

        boolean matches(RSNode node) {
            return monitor.get() == node && node.getWorldObj()
                .getTotalWorldTime() <= expires;
        }
    }

    private RSStorageMonitor() {}

    static void refresh(RSNode node, boolean immediate) {
        if (!immediate && RSAutomation.clock(node) % 5 != 0) return;
        long count = RSAutomation.count(node, node.filters[0]);
        if (count != node.displayAmount) {
            node.displayAmount = count;
            node.sync();
        }
    }

    static void insert(RSNode node, EntityPlayer player) {
        if (!node.allows(player, Permission.INSERT)) return;
        InventoryPlayer inventory = player.inventory;
        RSKey held = RSKey.of(inventory.getCurrentItem());
        boolean moved = false;
        if (held != null) {
            moved = insertSlot(node, player, inventory.currentItem);
            if (moved) track(node, player, held, 10);
        } else {
            // Double right-click with the now empty hand to move only identical stacks from main inventory.
            Interaction previous = INTERACTIONS.remove(player);
            if (previous == null || !previous.matches(node) || previous.item() == null) return;
            for (int i = 0; i < inventory.mainInventory.length && node.online() && !RSAutomation.pending(node); i++) {
                if (previous.item()
                    .sameItem(inventory.mainInventory[i])) moved |= insertSlot(node, player, i);
            }
        }
        if (moved) changed(node, player);
    }

    private static void track(RSNode node, EntityPlayer player, RSKey item, int duration) {
        INTERACTIONS.put(
            player,
            new Interaction(
                new WeakReference<>(node),
                item,
                node.getWorldObj()
                    .getTotalWorldTime() + duration));
    }

    private static boolean insertSlot(RSNode node, EntityPlayer player, int slot) {
        ItemStack held = player.inventory.mainInventory[slot];
        if (held == null || held.stackSize <= 0) return false;
        RSKey filter = node.filters[0];
        boolean fuzzy = node.config.getBoolean("fuzzy");
        RootStorage storage = node.network.storage();
        Actor actor = RSPlayerActor.of(player);
        if (!filter.isFluid()) {
            RSKey actual = RSKey.of(held);
            if (!filter.matches(actual, fuzzy)) return false;
            long accepted = storage.insert(actual, held.stackSize, Action.EXECUTE, actor);
            if (accepted <= 0) return false;
            player.inventory.decrStackSize(slot, (int) accepted);
            return true;
        }

        FluidStack fluid = RSFluids.contained(held);
        RSKey actual = RSKey.of(fluid);
        if (fluid == null || !filter.matches(actual, fuzzy)) return false;
        ItemStack empty = RSFluids.empty(held);
        if (empty == null || !RSContainer.fitsVanilla(empty)
            || storage.insert(actual, fluid.amount, Action.SIMULATE, actor) != fluid.amount) return false;
        long inserted = storage.insert(actual, fluid.amount, Action.EXECUTE, actor);
        if (inserted <= 0) return false;
        // A filled discrete container cannot represent a partial drain. Retain the balance on the monitor.
        if (inserted < fluid.amount) RSAutomation.retain(node, actual, fluid.amount - inserted);
        exchange(player, slot, empty);
        return true;
    }

    static void extract(RSNode node, EntityPlayer player) {
        if (!node.allows(player, Permission.EXTRACT) || !frontHit(node, player)) return;
        RSKey filter = node.filters[0];
        for (RSKey key : RSAutomation.candidates(node, filter)) {
            boolean moved = key.isFluid() ? fillContainer(node, player, key) : extractItem(node, player, key);
            if (moved) {
                track(node, player, null, 5);
                changed(node, player);
                return;
            }
            if (!node.online() || RSAutomation.pending(node)) return;
        }
        Interaction previous = INTERACTIONS.get(player);
        if (previous != null && previous.item() == null && previous.matches(node)) return;
        if (node.allows(player, Permission.OPEN) && node.allows(player, Permission.CRAFT)
            && RSAutomation.count(node, filter) == 0
            && RSCrafting.outputs(node.network)
                .contains(filter)) {
            RSMenu.openCrafting(player, node);
        }
    }

    private static boolean frontHit(RSNode node, EntityPlayer player) {
        if (player.worldObj != node.getWorldObj()) return false;
        // EntityPlayer.rayTrace is client-only in 1.7.10. Match Item.getMovingObjectPositionFromPlayer on the server.
        Vec3 start = Vec3.createVectorHelper(player.posX, player.posY + player.getEyeHeight(), player.posZ);
        Vec3 look = player.getLookVec();
        double reach = player instanceof EntityPlayerMP mp ? mp.theItemInWorldManager.getBlockReachDistance() : 5;
        Vec3 end = start.addVector(look.xCoord * reach, look.yCoord * reach, look.zCoord * reach);
        MovingObjectPosition hit = player.worldObj.func_147447_a(start, end, false, true, false);
        return hit != null && hit.blockX == node.xCoord
            && hit.blockY == node.yCoord
            && hit.blockZ == node.zCoord
            && hit.sideHit == node.facing;
    }

    private static boolean extractItem(RSNode node, EntityPlayer player, RSKey key) {
        int wanted = player.isSneaking() ? 1 : Math.min(key.limit(), player.inventory.getInventoryStackLimit());
        if (!RSContainer.fitsVanilla(key.item(wanted))) return false;
        long extracted = node.network.storage()
            .extract(key, wanted, Action.EXECUTE, RSPlayerActor.of(player));
        if (extracted <= 0) return false;
        give(player, key.item((int) extracted));
        return true;
    }

    private static boolean fillContainer(RSNode node, EntityPlayer player, RSKey key) {
        RootStorage storage = node.network.storage();
        Actor actor = RSPlayerActor.of(player);
        int available = (int) storage.extract(key, BUCKET_VOLUME, Action.SIMULATE, actor);
        if (available <= 0) return false;
        InventoryPlayer inventory = player.inventory;
        for (int i = 0; i < inventory.mainInventory.length; i++) {
            int slot = (inventory.currentItem + i) % inventory.mainInventory.length;
            ItemStack empty = inventory.mainInventory[slot];
            if (empty == null) continue;
            ItemStack filled = RSFluids.fill(empty, key.fluid(available));
            if (filled == null || !RSContainer.fitsVanilla(filled)) continue;
            FluidStack fluid = RSFluids.contained(filled);
            if (fluid == null || fluid.amount > available || !key.equals(RSKey.of(fluid))) continue;
            long extracted = storage.extract(key, fluid.amount, Action.EXECUTE, actor);
            if (extracted != fluid.amount) {
                RSAutomation.refund(node, key, extracted, storage, actor);
                return false;
            }
            exchange(player, slot, filled);
            return true;
        }
        // As in RS2's BucketPlayerInventoryInsertableStorage, the network is a second source of empty buckets.
        // Do not debit a bucket until Forge confirms that this exact fluid (including tags) fits it.
        if (available < BUCKET_VOLUME) return false;
        ItemStack bucket = new ItemStack(Items.bucket);
        RSKey bucketKey = RSKey.of(bucket);
        if (bucketKey == null) return false;
        ItemStack filled = RSFluids.fill(bucket, key.fluid(available));
        FluidStack fluid = RSFluids.contained(filled);
        if (fluid == null || fluid.amount != BUCKET_VOLUME || !key.sameFluid(fluid) || !RSContainer.fitsVanilla(filled))
            return false;
        if (!takeBucket(node, storage, actor, key, bucketKey)) return false;
        give(player, filled);
        return true;
    }

    static boolean takeBucket(RSNode node, Storage storage, Actor actor, RSKey fluid, RSKey bucket) {
        if (RSAutomation.pending(node) || storage.extract(bucket, 1, Action.SIMULATE, actor) != 1) return false;
        long extracted = storage.extract(fluid, BUCKET_VOLUME, Action.EXECUTE, actor);
        // Debit the bucket last, so a failed exchange can only owe one kind of resource.
        if (extracted == BUCKET_VOLUME && storage.extract(bucket, 1, Action.EXECUTE, actor) == 1) return true;
        RSAutomation.refund(node, fluid, extracted, storage, actor);
        return false;
    }

    private static void exchange(EntityPlayer player, int slot, ItemStack result) {
        player.inventory.decrStackSize(slot, 1);
        if (player.inventory.mainInventory[slot] == null) player.inventory.setInventorySlotContents(slot, result);
        else give(player, result);
    }

    private static void give(EntityPlayer player, ItemStack stack) {
        // Vanilla's creative-mode addItemStackToInventory discards overflow. Keep it as a physical drop instead.
        InventoryPlayer inventory = player.inventory;
        if (stack.isStackable()) {
            RSKey key = RSKey.of(stack);
            for (ItemStack existing : inventory.mainInventory) {
                if (key == null || !key.sameItem(existing)) {
                    continue;
                }
                int capacity = Math.min(existing.getMaxStackSize(), inventory.getInventoryStackLimit());
                int moved = Math.min(stack.stackSize, capacity - existing.stackSize);
                if (moved <= 0) continue;
                existing.stackSize += moved;
                stack.stackSize -= moved;
                if (stack.stackSize == 0) return;
            }
        }
        int empty = inventory.getFirstEmptyStack();
        if (empty >= 0) inventory.setInventorySlotContents(empty, stack);
        else player.func_146097_a(stack, false, false);
    }

    private static void changed(RSNode node, EntityPlayer player) {
        player.inventory.markDirty();
        player.openContainer.detectAndSendChanges();
        node.getWorldObj()
            .playSoundEffect(node.xCoord + .5, node.yCoord + .5, node.zCoord + .5, "random.pop", .2f, 1.5f);
        refresh(node, true);
    }
}
