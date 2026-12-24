package com.refinedmods.refinedstorage.legacy.storage;

import static com.refinedmods.refinedstorage.legacy.storage.RSStorageData.REFERENCE;
import static com.refinedmods.refinedstorage.legacy.storage.RSStorageData.USED;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.refinedmods.refinedstorage.api.storage.StateTrackedStorage;
import com.refinedmods.refinedstorage.api.storage.StorageState;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.network.RSNetwork;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;

/** Entry points for storage blocks, disk drives, disk interfaces and portable grids. */
public final class RSStorage {

    private static final Map<RSNode, DiskMount> MOUNTS = new IdentityHashMap<>();
    private static final Set<DiskMount> WAITING = new HashSet<>();
    private static boolean released;

    private RSStorage() {}

    /** ItemStorageVariant counts individual items. FluidStorageVariant counts buckets, converted here to mB. */
    public static long capacity(String id) {
        if (id == null) return 0;
        return switch (id) {
            case "1k_storage_disk", "1k_storage_block", "1k_storage_part" -> 1024;
            case "4k_storage_disk", "4k_storage_block", "4k_storage_part" -> 4096;
            case "16k_storage_disk", "16k_storage_block", "16k_storage_part" -> 16384;
            case "64k_storage_disk", "64k_storage_block", "64k_storage_part" -> 65536;
            case "64b_fluid_storage_disk", "64b_fluid_storage_block", "64b_fluid_storage_part" -> 64000;
            case "256b_fluid_storage_disk", "256b_fluid_storage_block", "256b_fluid_storage_part" -> 256000;
            case "1024b_fluid_storage_disk", "1024b_fluid_storage_block", "1024b_fluid_storage_part" -> 1024000;
            case "4096b_fluid_storage_disk", "4096b_fluid_storage_block", "4096b_fluid_storage_part" -> 4096000;
            case "creative_storage_disk", "creative_storage_block", "creative_fluid_storage_disk", "creative_fluid_storage_block" -> Long.MAX_VALUE;
            default -> 0;
        };
    }

    public static boolean isFluid(String id) {
        return id != null && id.contains("_fluid_storage_");
    }

    /** Client-safe display hint. The repository is authoritative even when a copied item has a stale count. */
    public static long stored(ItemStack stack) {
        return stack != null && stack.hasTagCompound() ? Math.max(
            0,
            stack.getTagCompound()
                .getLong(USED))
            : 0;
    }

    public static long stored(RSNode node) {
        if (RSContent.isStorageBlock(node.id)) return Math.max(0, node.data.getLong(USED));
        long total = 0;
        for (int i = 0; i < node.slots(); i++) {
            long amount = stored(node.getStackInSlot(i));
            if (amount > Long.MAX_VALUE - total) return Long.MAX_VALUE;
            total += amount;
        }
        return total;
    }

    /** Only fresh media can be proven empty outside the server's world context. */
    public static boolean empty(ItemStack stack) {
        if (stack == null || stack.stackSize != 1) return false;
        String kind = RSContent.id(stack);
        if ((!RSContent.isDisk(kind) && !RSContent.isStorageBlock(kind)) || capacity(kind) == 0) return false;
        NBTTagCompound tag = stack.getTagCompound();
        return tag == null || (!tag.hasKey(REFERENCE) && !tag.hasKey(USED));
    }

    /** Commit point for server-side disassembly. Never consult the item tooltip count to decide this. */
    public static boolean removeIfEmpty(World world, ItemStack stack) {
        if (world == null || world.isRemote || stack == null || stack.stackSize != 1) return false;
        String kind = RSContent.id(stack);
        if (!RSContent.isDisk(kind) && !RSContent.isStorageBlock(kind)) return false;
        if (empty(stack)) return true;
        RSStorageData data = RSStorageData.get(world);
        return data != null && data.removeIfEmpty(stack.getTagCompound(), kind);
    }

    public static boolean upgrade(RSNode node, EntityPlayer player, ItemStack held) {
        return DiskUpgrade.inDrive(node, player, held, MOUNTS.get(node));
    }

    public static ItemStack upgradeHeld(EntityPlayer player, ItemStack held) {
        return DiskUpgrade.inHotbar(player, held);
    }

    public static void tooltip(ItemStack stack, List<String> lines) {
        String kind = RSContent.id(stack);
        if (kind.endsWith("_storage_part") && capacity(kind) > (isFluid(kind) ? 64000 : 1024)) {
            lines.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("refinedstorage.storage.expand_held"));
            lines.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("refinedstorage.storage.expand_drive"));
        }
    }

    public static void readDrop(RSNode node, ItemStack stack) {
        if (RSContent.isStorageBlock(node.id) && stack != null && stack.hasTagCompound()) {
            copyReference(stack.getTagCompound(), node.data);
        }
    }

    public static void writeDrop(RSNode node, ItemStack stack) {
        if (RSContent.isStorageBlock(node.id) && stack != null
            && (node.data.hasKey(REFERENCE) || node.data.hasKey(USED))) {
            copyReference(node.data, tag(stack));
        }
    }

    private static void copyReference(NBTTagCompound from, NBTTagCompound to) {
        if (from.hasKey(REFERENCE)) to.setString(REFERENCE, from.getString(REFERENCE));
        if (from.hasKey(USED)) to.setLong(USED, from.getLong(USED));
    }

    static NBTTagCompound tag(ItemStack stack) {
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        return stack.getTagCompound();
    }

    static void updateHint(RSNode node, NBTTagCompound tag, StorageDisk disk, boolean inserted) {
        long before = tag.getLong(USED);
        long now = disk.getStored();
        if (before == now && !inserted) return;
        tag.setLong(USED, now);
        // Handheld grids are transient tile objects. The menu copies their slot back to the held item.
        if (node.data.getBoolean("handheld") || node.isInvalid()) return;
        if (inserted || light(disk.kind, now) != light(disk.kind, before)) {
            node.sync();
        } else {
            // Only a cached display count changed. RSNode.markDirty avoids comparator callbacks.
            node.markDirty();
        }
    }

    private static int light(String kind, long amount) {
        long limit = capacity(kind);
        if (limit == Long.MAX_VALUE) return StorageState.NORMAL.ordinal();
        if (limit <= 0) return StorageState.INACTIVE.ordinal();
        return StateTrackedStorage.computeState(limit, amount)
            .ordinal();
    }

    /** Server-side LED state in upstream StorageState order. Only the small resulting ordinal is synchronized. */
    public static int state(RSNode node, int slot) {
        boolean block = RSContent.isStorageBlock(node.id);
        if (slot < 0 || slot >= (block ? 1 : node.slots())) return StorageState.NONE.ordinal();
        ItemStack stack = block ? null : node.getStackInSlot(slot);
        if (!block && stack == null) return StorageState.NONE.ordinal();
        boolean portable = RSContent.isPortable(node.id);
        boolean active = portable ? !RSEnergy.required() || RSEnergy.energy(node) > 0 : node.active;
        if (!active) return StorageState.INACTIVE.ordinal();
        DiskMount mount = MOUNTS.get(node);
        if (mount == null && !portable) return StorageState.INACTIVE.ordinal();
        if (mount != null && !mount.present(slot)) return StorageState.INACTIVE.ordinal();
        return block ? light(node.id, stored(node)) : light(RSContent.id(stack), stored(stack));
    }

    public static void mount(RSNetwork network, RSNode node) {
        if (network == null
            || (!node.is("disk_drive") && !node.is("disk_interface") && !RSContent.isStorageBlock(node.id))) return;
        detach(node);
        RSStorageData data = RSStorageData.get(node.getWorldObj());
        if (data == null) return;
        DiskMount mount = new DiskMount(node, network, data);
        MOUNTS.put(node, mount);
        if (mount.load()) WAITING.add(mount);
        // Interface slots reserve their media but are never part of the network's visible stock.
        if (!node.is("disk_interface")) mount.root.addSource(mount);
    }

    public static void unmount(RSNetwork network, RSNode node) {
        DiskMount mount = MOUNTS.get(node);
        if (mount != null && mount.network == network) detach(node);
    }

    private static void detach(RSNode node) {
        DiskMount old = MOUNTS.remove(node);
        if (old == null) return;
        WAITING.remove(old);
        old.close();
        released = true;
    }

    /** A disk crossing networks may be inserted before the previous drive receives its removal callback. */
    public static void retryMounts() {
        if (!released) return;
        released = false;
        if (WAITING.isEmpty()) return;
        for (DiskMount pending : new ArrayList<>(WAITING)) {
            if (!pending.load()) WAITING.remove(pending);
        }
    }

    public static RootStorage portable(RSNode node) {
        if (!RSContent.isPortable(node.id) || node.isInvalid()) return null;
        DiskMount open = MOUNTS.get(node);
        if (open != null && open.present(0)) return open.root;
        detach(node);
        if (node.getStackInSlot(0) == null) return null;
        RSStorageData data = RSStorageData.get(node.getWorldObj());
        if (data == null) return null;
        DiskMount mount = new DiskMount(node, null, data);
        mount.load();
        if (!mount.present(0)) {
            mount.close();
            return null;
        }
        MOUNTS.put(node, mount);
        mount.root.addSource(mount);
        return mount.root;
    }

    public static void closePortable(RSNode node) {
        if (RSContent.isPortable(node.id)) detach(node);
    }

    /**
     * Drives and disk interfaces participate in the network's two-pass unmount/mount operation.
     */
    public static void disconnected(RSNode node) {
        closePortable(node);
    }

    public static void tick(RSNode node) {
        if (!node.is("disk_interface") || !node.online()) return;
        DiskMount mount = MOUNTS.get(node);
        if (mount != null && mount.network == node.network) DiskInterface.tick(node, mount);
    }

    public static void clear() {
        for (RSNode node : new ArrayList<>(MOUNTS.keySet())) {
            detach(node);
        }
        WAITING.clear();
        released = false;
    }
}
