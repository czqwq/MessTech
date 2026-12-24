package com.refinedmods.refinedstorage.legacy.automation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.Storage;
import com.refinedmods.refinedstorage.api.storage.TransferHelper;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.craft.RSCrafting;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

/** Server dispatch and common storage operations for the Forge automation nodes. */
public final class RSAutomation {

    private static final String PENDING = "TransferRemainder";
    private static final String DROP = "RSAutomation";
    static final Actor MACHINE = () -> "Refined Storage";
    public static final int OK = 0;
    public static final int DESTINATION_BLOCKED = 1;
    public static final int MISSING = 2;
    public static final int CRAFTING = 3;
    public static final int CRAFT_FAILED = 4;
    public static final int RETURN_BLOCKED = 5;

    // Server-only, short-lived UI state. Never persist indicators in settings or retain unloaded tiles.
    private static final Map<RSNode, TransferResult[]> RESULTS = new WeakHashMap<>();

    private record TransferResult(RSKey filter, int status, RSKey requested, long tick) {}

    private RSAutomation() {}

    public static void tick(RSNode node) {
        if (node.getWorldObj() == null || node.getWorldObj().isRemote) return;
        if (node.is("detector")) {
            updateDetector(node);
            return;
        }
        if (!node.online()) return;
        if (!flush(node)) return;
        switch (node.id) {
            case "importer", "exporter" -> RSTransfer.tick(node);
            case "interface" -> {
                if (node instanceof RSInterfaceNode iface) iface.balance();
            }
            case "storage_monitor" -> RSStorageMonitor.refresh(node, false);
            default -> {}
        }
    }

    /** Right click inserts. Sneaking or using an unconfigured monitor opens its filter. */
    public static boolean activate(RSNode node, EntityPlayer player) {
        if (!node.is("storage_monitor") || player.isSneaking() || node.filters[0] == null) return false;
        if (node.online() && !player.worldObj.isRemote && node.allows(player, Permission.OPEN) && flush(node)) {
            RSStorageMonitor.insert(node, player);
        }
        return true;
    }

    public static void attack(RSNode node, EntityPlayer player) {
        if (node.is("storage_monitor") && !player.worldObj.isRemote
            && node.online()
            && node.filters[0] != null
            && node.allows(player, Permission.OPEN)
            && flush(node)) {
            RSStorageMonitor.extract(node, player);
        }
    }

    private static void updateDetector(RSNode node) {
        RSKey key = node.filters[0];
        boolean enabled = key != null && node.online();
        long amount = enabled ? count(node, key) : 0;
        boolean signal = enabled && compare(node.config.getInteger("mode"), amount, node.amounts[0]);
        node.displayAmount = amount;
        // DetectorBlockEntity waits a full second in both directions. Startup and graph rebuilds may briefly
        // expose empty storage or an inactive network. Do not turn either transient into a redstone pulse.
        if (node.signal == signal) {
            node.signalTicks = 0;
            return;
        }
        if (++node.signalTicks < 20) return;
        node.signalTicks = 0;
        node.signal = signal;
        node.sync();
        World world = node.getWorldObj();
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            int x = node.xCoord + side.offsetX;
            int y = node.yCoord + side.offsetY;
            int z = node.zCoord + side.offsetZ;
            if (world.blockExists(x, y, z)) world.notifyBlockOfNeighborChange(x, y, z, node.getBlockType());
        }
    }

    static boolean compare(int mode, long amount, long threshold) {
        return switch (mode) {
            case 1 -> amount > threshold;
            case 2 -> amount == threshold;
            case 3 -> amount < threshold;
            case 4 -> amount <= threshold;
            case 5 -> amount != threshold;
            default -> amount >= threshold;
        };
    }

    static long count(RSNode node, RSKey key) {
        if (key == null || !node.online()) return 0;
        RootStorage storage = node.network.storage();
        if (!node.config.getBoolean("fuzzy")) return storage.get(key);
        long amount = 0;
        for (ResourceAmount entry : storage.getAll()) {
            if (entry.resource() instanceof RSKey actual && key.matches(actual, true)) {
                if (Long.MAX_VALUE - amount < entry.amount()) return Long.MAX_VALUE;
                amount += entry.amount();
            }
        }
        return amount;
    }

    /** Snapshot matching keys before mutation. Always transfer the actual key, including its tag and metadata. */
    static List<RSKey> candidates(RSNode node, RSKey key) {
        if (!node.config.getBoolean("fuzzy")) return Collections.singletonList(key);
        List<RSKey> result = new ArrayList<>();
        result.add(key);
        for (ResourceAmount entry : node.network.storage()
            .getAll()) {
            if (entry.resource() instanceof RSKey actual && !key.equals(actual) && key.matches(actual, true)) {
                result.add(actual);
            }
        }
        return result;
    }

    static long clock(RSNode node) {
        return node.getWorldObj()
            .getTotalWorldTime() + node.xCoord * 31L
            + node.yCoord * 17L
            + node.zCoord * 13L;
    }

    /** Last result per physical filter position, including gaps and repeated resource keys. */
    public static int status(RSNode node, int slot) {
        if (node == null || !node.online() || slot < 0 || slot >= node.filterSlots()) return OK;
        TransferResult[] results = RESULTS.get(node);
        TransferResult last = results == null ? null : results[slot];
        return last == null || !last.filter.equals(node.filters[slot]) ? OK : last.status;
    }

    public static void result(RSNode node, int slot, int status) {
        RSKey filter = node.filters[slot];
        if (filter == null || status == OK) {
            TransferResult[] results = RESULTS.get(node);
            if (results != null) results[slot] = null;
            return;
        }
        TransferResult[] results = RESULTS.computeIfAbsent(node, n -> new TransferResult[n.filters.length]);
        TransferResult last = results[slot];
        if (last == null || last.status != status || !last.filter.equals(filter) || last.requested != null) {
            results[slot] = new TransferResult(filter, status, null, 0);
        }
    }

    public static void request(RSNode node, int slot, RSKey key, long shortage) {
        if (shortage <= 0 || node.upgrades("autocrafting_upgrade") <= 0) {
            result(node, slot, MISSING);
            return;
        }
        // A rotating exporter may never visit this slot on an exact multiple of 20 ticks.
        // Rate-limit from the last actual attempt for this slot instead.
        TransferResult[] results = RESULTS.computeIfAbsent(node, n -> new TransferResult[n.filters.length]);
        TransferResult last = results[slot];
        long now = clock(node);
        RSKey filter = node.filters[slot];
        if (filter == null) return;
        if (last != null && last.filter.equals(filter)
            && key.equals(last.requested)
            && now >= last.tick
            && now - last.tick < 20) return;
        int status = MISSING;
        if (RSCrafting.outputs(node.network)
            .contains(key)) {
            status = RSCrafting.ensure(node, key, shortage) ? CRAFTING : CRAFT_FAILED;
        }
        results[slot] = new TransferResult(filter, status, key, now);
    }

    /**
     * TransferHelper accepts a fallback for simulation/commit mismatches. Output-only source slots, full drives or
     * disappearing tanks can reject that refund too. Keep this final remainder on the tile, never in the filter.
     */
    static long move(RSNode node, RSKey key, long amount, Storage source, Storage destination) {
        if (amount <= 0 || pending(node)) return 0;
        return TransferHelper
            .transfer(key, amount, MACHINE, source, destination, (resource, leftover, action, actor) -> {
                if (action == Action.EXECUTE) refund(node, key, leftover, source, actor);
                return leftover;
            });
    }

    static void refund(RSNode node, RSKey key, long amount, Storage source, Actor actor) {
        if (amount <= 0) return;
        long returned = source.insert(key, amount, Action.EXECUTE, actor);
        if (returned < amount) retain(node, key, amount - returned);
    }

    static boolean pending(RSNode node) {
        return node.data.hasKey(PENDING, 10);
    }

    static void retain(RSNode node, RSKey key, long amount) {
        if (amount <= 0) return;
        NBTTagCompound pending = new NBTTagCompound();
        pending.setTag("Key", key.write());
        pending.setLong("Amount", amount);
        node.data.setTag(PENDING, pending);
        node.markDirty();
    }

    private static boolean flush(RSNode node) {
        if (!pending(node)) return true;
        NBTTagCompound pending = node.data.getCompoundTag(PENDING);
        RSKey key = RSKey.read(pending.getCompoundTag("Key"));
        long amount = pending.getLong("Amount");
        if (key == null || amount <= 0) return false;
        long inserted = node.network.storage()
            .insert(key, amount, Action.EXECUTE, MACHINE);
        if (inserted <= 0) return false;
        if (inserted < amount) pending.setLong("Amount", amount - inserted);
        else node.data.removeTag(PENDING);
        node.markDirty();
        // An external inventory can disconnect the machine in its insertion callback.
        return inserted == amount && node.online();
    }

    /** Carry only real buffered contents across break/place. Upgrades and item inventory drop separately. */
    public static void writeDrop(RSNode node, ItemStack stack) {
        if (stack == null) return;
        NBTTagCompound cargo = new NBTTagCompound();
        if (pending(node)) cargo.setTag(
            PENDING,
            node.data.getCompoundTag(PENDING)
                .copy());
        if (node instanceof RSInterfaceNode iface) iface.writeFluids(cargo);
        if (cargo.hasNoTags()) return;
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        stack.getTagCompound()
            .setTag(DROP, cargo);
    }

    public static void readDrop(RSNode node, ItemStack stack) {
        if (stack == null || !stack.hasTagCompound()
            || !stack.getTagCompound()
                .hasKey(DROP, 10))
            return;
        NBTTagCompound cargo = stack.getTagCompound()
            .getCompoundTag(DROP);
        if (node instanceof RSInterfaceNode iface) iface.readFluids(cargo);
        if (node.is("importer") || node.is("exporter") || node.is("storage_monitor")) {
            NBTTagCompound remainder = cargo.getCompoundTag(PENDING);
            RSKey key = RSKey.read(remainder.getCompoundTag("Key"));
            long amount = remainder.getLong("Amount");
            if (key != null && amount > 0 && amount <= Integer.MAX_VALUE) retain(node, key, amount);
        }
        node.markDirty();
    }
}
