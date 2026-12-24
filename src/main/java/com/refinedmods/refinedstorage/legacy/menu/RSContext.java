package com.refinedmods.refinedstorage.legacy.menu;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.world.World;

import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;
import com.refinedmods.refinedstorage.legacy.storage.RSStorage;
import com.refinedmods.refinedstorage.legacy.wireless.RSWireless;

/** Binds one vanilla container to a placed node, a portable disk, or a particular wireless terminal. */
public final class RSContext {

    private static final Map<RSNode, Integer> PORTABLE_VIEWERS = new IdentityHashMap<>();

    public final RSNode node;
    public final EntityPlayer player;
    public final String id;
    public final boolean wireless;
    public final boolean handheld;
    public final boolean portable;
    final int session;
    final int slot;

    private final boolean shortcut;
    private final String device;
    private final World world;
    private final long openedAt;
    private final List<Runnable> cleanups = new ArrayList<>();
    private ItemStack original;
    private ItemStack storedDisk;
    private NBTBase storedDiskTag;
    private boolean acceptedCopy;
    private boolean opened;
    private boolean closed;
    private int clientPermissions = -1;

    RSContext(EntityPlayer player, RSNode node, String id, int session, int slot, boolean shortcut) {
        this.player = player;
        this.node = node;
        this.id = id;
        this.session = session;
        this.slot = slot;
        this.shortcut = shortcut;
        this.handheld = slot >= 0;
        this.portable = id.equals("portable_grid");
        this.wireless = RSContent.isWireless(id);
        this.world = player.worldObj;
        this.openedAt = world.getTotalWorldTime();
        this.original = held();
        this.device = handheld ? RSContent.id(original) : node.id;
        if (portable && handheld) rememberDisk();
    }

    /** The slot reference also supports a shortcut that opens a terminal from the player's main inventory. */
    public ItemStack held() {
        return handheld ? player.inventory.getStackInSlot(slot) : null;
    }

    public boolean locked(Slot candidate) {
        return handheld && candidate != null && candidate.isSlotInInventory(player.inventory, slot);
    }

    public long energy() {
        return handheld ? RSEnergy.energy(held()) : RSEnergy.energy(node);
    }

    public long capacity() {
        return handheld ? RSEnergy.capacity(RSContent.id(held())) : RSEnergy.capacity(node);
    }

    public void onClose(Runnable callback) {
        if (closed) callback.run();
        else cleanups.add(callback);
    }

    private boolean sameStack() {
        ItemStack current = held();
        if (current == null || current.stackSize != 1
            || !device.equals(RSContent.id(current))
            || (!shortcut && player.inventory.currentItem != slot)) return false;
        // A charger may edit energy in place. A replaced disk, even inside the same terminal object,
        // must never be overwritten by the menu's old mount.
        if (portable && !Objects.equals(storedDiskTag, RSMenu.diskTag(current))) return false;
        if (current == original) return true;
        // NetHandlerPlayServer copies the selected stack on the C08 activation path, between the initial
        // open and the next detectAndSendChanges. Never accept a replacement on a later tick or another slot.
        if (shortcut || acceptedCopy
            || !(player instanceof EntityPlayerMP mp)
            || !mp.isChangingQuantityOnly
            || openedAt != world.getTotalWorldTime()
            || !ItemStack.areItemStacksEqual(original, current)) return false;
        acceptedCopy = true;
        original = current;
        return true;
    }

    public boolean valid() {
        if (closed || world != player.worldObj) return false;
        if (world.isRemote) return true;
        if (!player.isEntityAlive() || node.isInvalid()) return false;
        if (handheld) {
            if (!sameStack()) return false;
            if (wireless) {
                return shortcut ? RSWireless.valid(node, player, held(), slot) : RSWireless.valid(node, player, held());
            }
            return true;
        }
        return node.getWorldObj() == world && device.equals(node.id)
            && player.getDistanceSq(node.xCoord + 0.5D, node.yCoord + 0.5D, node.zCoord + 0.5D) <= 64D
            && RSNode.at(world, node.xCoord, node.yCoord, node.zCoord) == node
            && allows(Permission.OPEN)
            && (!node.is("security_manager") || allows(Permission.SECURITY));
    }

    public boolean allows(Permission permission) {
        if (closed || permission == null) return false;
        if (world.isRemote) return (clientPermissions & 1 << permission.ordinal()) != 0;
        if (wireless) return RSAccess.allowsPlayerNetwork(node.network, player, permission);
        if (handheld) return true;
        return node.allows(player, permission);
    }

    int permissions() {
        int mask = 0;
        for (Permission permission : Permission.values()) {
            if (allows(permission)) mask |= 1 << permission.ordinal();
        }
        return mask;
    }

    void permissions(int mask) {
        if (world.isRemote) clientPermissions = mask;
    }

    public RootStorage storage() {
        if (world.isRemote || !valid()) return null;
        if (portable) {
            // A disabled placed grid can still be opened to remove its disk or change redstone mode.
            if (!handheld && !node.enabled()) return null;
            if (!charge(1, true)) return null;
            RootStorage storage = RSStorage.portable(node);
            saveDisk();
            return storage;
        }
        if (wireless) {
            // The bound node locates the network. Its own redstone mode only gates its local device.
            if (node.network == null || !node.network.online() || !charge(1, true)) return null;
            return node.network.storage();
        }
        return node.online() && node.network != null ? node.network.storage() : null;
    }

    public boolean charge(int amount, boolean simulate) {
        return charge((long) amount, simulate);
    }

    public boolean charge(long amount, boolean simulate) {
        if (world.isRemote || amount < 0 || !valid()) return false;
        if (!portable && !wireless) return true;
        if (!handheld) return RSEnergy.use(node, amount, simulate);
        if (!RSEnergy.use(held(), amount, simulate)) return false;
        if (!simulate) {
            if (portable) node.energy = RSEnergy.energy(held());
            player.inventory.markDirty();
        }
        return true;
    }

    /** Opening an empty battery still allows the owner to safely remove the disk. */
    void begin() {
        if (opened || closed || world.isRemote) return;
        opened = true;
        if (!portable) return;
        PORTABLE_VIEWERS.merge(node, 1, Integer::sum);
        if (handheld) node.energy = RSEnergy.energy(held());
        charge(Math.min(RSEnergy.portableOpen(), RSEnergy.energy(node)), false);
        changed();
    }

    public void changed() {
        if (world.isRemote || !valid()) return;
        if (portable) {
            // A swap must release the old disk immediately, including when the slot is now empty.
            RSStorage.portable(node);
            saveDisk();
        }
        if (handheld) player.inventory.markDirty();
    }

    /** Propagate the UUID allocated on first mount and count changes before the player can move the device. */
    void saveDisk() {
        if (!portable || !handheld || world.isRemote || closed || !sameStack()) return;
        ItemStack current = node.getStackInSlot(0);
        if (ItemStack.areItemStacksEqual(current, storedDisk)) return;
        RSMenu.writePortable(node, held());
        rememberDisk();
        player.inventory.markDirty();
    }

    private void rememberDisk() {
        storedDisk = ItemStack.copyItemStack(node.getStackInSlot(0));
        NBTBase tag = RSMenu.diskTag(held());
        storedDiskTag = tag == null ? null : tag.copy();
    }

    void close() {
        if (world.isRemote || closed) return;
        try {
            saveDisk();
        } finally {
            closed = true;
            // A listener failing during a network rebuild must not strand the portable drive's disk lease.
            for (Runnable cleanup : cleanups) {
                try {
                    cleanup.run();
                } catch (RuntimeException failure) {
                    RefinedStorage.LOG.warn("Failed to detach a Refined Storage menu listener", failure);
                }
            }
            cleanups.clear();
            releasePortable();
        }
    }

    private void releasePortable() {
        if (!portable || !opened) return;
        Integer viewers = PORTABLE_VIEWERS.get(node);
        if (viewers != null && viewers > 1) {
            PORTABLE_VIEWERS.put(node, viewers - 1);
        } else {
            PORTABLE_VIEWERS.remove(node);
            RSStorage.closePortable(node);
        }
    }

    static void shutdown() {
        for (RSNode node : PORTABLE_VIEWERS.keySet()) RSStorage.closePortable(node);
        PORTABLE_VIEWERS.clear();
    }
}
