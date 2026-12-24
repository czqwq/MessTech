package com.refinedmods.refinedstorage.legacy;

import java.util.Arrays;
import java.util.UUID;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.refinedmods.refinedstorage.legacy.automation.RSAutomation;
import com.refinedmods.refinedstorage.legacy.craft.RSCrafting;
import com.refinedmods.refinedstorage.legacy.network.RSNetwork;
import com.refinedmods.refinedstorage.legacy.network.RSNetworks;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.storage.RSStorage;
import com.refinedmods.refinedstorage.legacy.world.RSWorld;

/**
 * Common lifecycle of a Forge device. Only loaded server tiles participate in the graph. The client receives
 * the visual projection of a node, never a copy of the inventories, security policies or task storage.
 */
public class RSNode extends TileEntity implements ISidedInventory {

    private static final int[] NO_SLOTS = new int[0];
    public String id;
    public int facing = ForgeDirection.NORTH.ordinal();
    public int roll;
    public int color;
    public boolean active;
    public boolean signal;
    public int signalTicks;
    public boolean linkError;
    public int diskStates;
    public long displayAmount;
    public long energy;
    public UUID owner;
    public String ownerName = "";
    public final NBTTagCompound config = new NBTTagCompound();
    public final NBTTagCompound data = new NBTTagCompound();
    public final RSKey[] filters = new RSKey[9];
    public final long[] amounts = new long[9];
    public int priority;
    public int redstone;
    public long revision;
    public RSNetwork network;
    private ItemStack[] inventory;
    private boolean registered;
    private boolean detached;
    boolean creativeBreak;
    boolean wrenched;

    public RSNode() {
        this("");
    }

    public RSNode(String id) {
        initialize(id);
    }

    final void initialize(String kind) {
        id = kind;
        color = RSContent.defaultColor(id);
        Arrays.fill(amounts, 1);
        inventory = new ItemStack[RSSlots.normal(id) + RSSlots.upgrades(id)];
        if (is("relay")) redstone = 2;
        if (defaultBlacklist()) config.setBoolean("blacklist", true);
    }

    private boolean defaultBlacklist() {
        return switch (id) {
            case "relay", "disk_drive", "disk_interface", "external_storage", "importer", "destructor" -> true;
            default -> RSContent.isStorageBlock(id);
        };
    }

    public static RSNode at(World world, int x, int y, int z) {
        if (world == null || !world.blockExists(x, y, z)) return null;
        return world.getTileEntity(x, y, z) instanceof RSNode node && !node.isInvalid() ? node : null;
    }

    public final boolean is(String kind) {
        return kind.equals(id);
    }

    public ForgeDirection direction() {
        return ForgeDirection.getOrientation(facing);
    }

    public TileEntity target() {
        ForgeDirection side = direction();
        int x = xCoord + side.offsetX;
        int y = yCoord + side.offsetY;
        int z = zCoord + side.offsetZ;
        if (worldObj == null || side == ForgeDirection.UNKNOWN || !worldObj.blockExists(x, y, z)) return null;
        TileEntity other = worldObj.getTileEntity(x, y, z);
        return other == null || other.isInvalid() ? null : other;
    }

    public boolean enabled() {
        if (redstone == 0) return true;
        return powered() == (redstone == 1);
    }

    public boolean powered() {
        if (worldObj == null || yCoord < 0 || !worldObj.blockExists(xCoord, yCoord, zCoord)) return false;
        // Avoid forcing an adjacent chunk when a solid block forwards a strong signal.
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            int x = xCoord + side.offsetX;
            int y = yCoord + side.offsetY;
            int z = zCoord + side.offsetZ;
            if (!worldObj.blockExists(x, y, z)) continue;
            var neighbor = worldObj.getBlock(x, y, z);
            if (!neighbor.shouldCheckWeakPower(worldObj, x, y, z, side.ordinal())) {
                if (neighbor.isProvidingWeakPower(worldObj, x, y, z, side.ordinal()) > 0) return true;
                continue;
            }
            for (ForgeDirection source : ForgeDirection.VALID_DIRECTIONS) {
                int sx = x + source.offsetX;
                int sy = y + source.offsetY;
                int sz = z + source.offsetZ;
                if (worldObj.blockExists(sx, sy, sz)
                    && worldObj.isBlockProvidingPowerTo(sx, sy, sz, source.ordinal()) > 0) return true;
            }
        }
        return false;
    }

    public boolean online() {
        return active && !isInvalid() && !detached && network != null && network.online();
    }

    public boolean allows(EntityPlayer player, RSAccess.Permission permission) {
        return RSAccess.allows(this, player, permission);
    }

    public boolean matches(RSKey key) {
        if (key == null) return false;
        boolean blacklist = config.getBoolean("blacklist");
        boolean fuzzy = config.getBoolean("fuzzy");
        boolean empty = true;
        for (RSKey filter : filters) {
            if (filter == null) continue;
            if (filter.matches(key, fuzzy)) return !blacklist;
            empty = false;
        }
        return blacklist || (empty && !defaultBlacklist());
    }

    @Override
    public void updateEntity() {
        if (worldObj == null || worldObj.isRemote || isInvalid() || yCoord < 0) return;
        if (detached) {
            // Forge can reuse a dormant chunk without calling validate() on its tiles.
            if (at(worldObj, xCoord, yCoord, zCoord) != this) return;
            detached = false;
        }
        if (!registered) {
            if (!RSContent.isPortable(id)) RSNetworks.register(this);
            registered = true;
        }
        if (RSContent.isController(id) || RSContent.isPortable(id)) RSEnergy.tick(this);
        if (RSCrafting.host(this)) RSCrafting.tick(this);
        if (!online() && !is("detector")) return;
        switch (id) {
            case "importer", "exporter", "detector", "interface", "storage_monitor" -> RSAutomation.tick(this);
            case "constructor", "destructor" -> RSWorld.tick(this);
            case "disk_interface" -> RSStorage.tick(this);
            default -> {}
        }
    }

    public void disconnect() {
        if (detached || worldObj == null || worldObj.isRemote || yCoord < 0) return;
        detached = true;
        if (RSCrafting.host(this)) RSCrafting.remove(this);
        RSNetworks.remove(this);
        RSStorage.disconnected(this);
        RSEnergy.unload(this);
        registered = false;
    }

    @Override
    public void validate() {
        super.validate();
        detached = false;
    }

    @Override
    public void invalidate() {
        disconnect();
        super.invalidate();
    }

    @Override
    public void onChunkUnload() {
        disconnect();
        super.onChunkUnload();
    }

    @Override
    public void markDirty() {
        // Vanilla additionally asks comparators to recheck every neighbor. Changes in charge or stored totals
        // are frequent and these machines have no comparator output. Detectors explicitly notify their neighbors.
        if (worldObj != null && !worldObj.isRemote && yCoord >= 0 && !isInvalid() && !detached) {
            worldObj.markTileEntityChunkModified(xCoord, yCoord, zCoord, this);
        }
    }

    public void sync() {
        markDirty();
        if (worldObj != null && !worldObj.isRemote
            && yCoord >= 0
            && !isInvalid()
            && !detached
            && worldObj.blockExists(xCoord, yCoord, zCoord)) {
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        }
    }

    public void changed() {
        revision++;
        if (worldObj == null || worldObj.isRemote || yCoord < 0 || detached) return;
        if (is("autocrafter")) RSCrafting.changed(this);
        if (is("security_manager") && network != null) RSAccess.changed(this);
        if (registered) RSNetworks.changed(this);
        sync();
    }

    public int slots() {
        return RSSlots.normal(id);
    }

    public int upgradeSlots() {
        return RSSlots.upgrades(id);
    }

    public int filterSlots() {
        return RSSlots.filters(id);
    }

    public int slotLimit(int index) {
        return RSSlots.limit(id, index);
    }

    public int upgrades(String upgrade) {
        int count = 0;
        for (int i = slots(); i < inventory.length; i++) {
            if (upgrade.equals(RSContent.id(inventory[i]))) count++;
        }
        return count;
    }

    @Override
    public int getSizeInventory() {
        return inventory.length;
    }

    @Override
    public ItemStack getStackInSlot(int index) {
        return index >= 0 && index < inventory.length ? inventory[index] : null;
    }

    @Override
    public ItemStack decrStackSize(int index, int count) {
        ItemStack stored = getStackInSlot(index);
        if (stored == null || count <= 0) return null;
        ItemStack result;
        if (count >= stored.stackSize) {
            result = stored;
            inventory[index] = null;
        } else {
            result = stored.splitStack(count);
        }
        inventoryChanged(index);
        return result;
    }

    @Override
    public ItemStack getStackInSlotOnClosing(int index) {
        return decrStackSize(index, Integer.MAX_VALUE);
    }

    @Override
    public void setInventorySlotContents(int index, ItemStack stack) {
        if (index < 0 || index >= inventory.length) return;
        inventory[index] = stack != null && stack.stackSize > 0 ? stack : null;
        inventoryChanged(index);
    }

    private void inventoryChanged(int index) {
        if (RSContent.isPortable(id) && worldObj != null && !worldObj.isRemote) RSStorage.closePortable(this);
        if ((is("interface") && index < slots()) || is("pattern_grid") || is("crafting_grid")) {
            revision++;
            markDirty();
        } else {
            changed();
        }
    }

    @Override
    public boolean isItemValidForSlot(int index, ItemStack stack) {
        return RSSlots.accepts(this, index, stack);
    }

    @Override
    public int getInventoryStackLimit() {
        return is("interface") || is("crafting_grid") || is("pattern_grid") ? 64 : 1;
    }

    @Override
    public String getInventoryName() {
        String name = config.getString("name");
        return name.isEmpty() ? "tile.refinedstorage." + id + ".name" : name;
    }

    @Override
    public boolean hasCustomInventoryName() {
        return !config.getString("name")
            .isEmpty();
    }

    @Override
    public boolean isUseableByPlayer(EntityPlayer player) {
        return player != null && player.worldObj == worldObj
            && at(worldObj, xCoord, yCoord, zCoord) == this
            && player.getDistanceSq(xCoord + .5, yCoord + .5, zCoord + .5) <= 64
            && allows(player, RSAccess.Permission.OPEN);
    }

    @Override
    public void openInventory() {}

    @Override
    public void closeInventory() {}

    private boolean automatable() {
        return is("interface") || ((is("disk_drive") || is("disk_interface")) && !RSAccess.secured(this));
    }

    @Override
    public int[] getAccessibleSlotsFromSide(int side) {
        if (!automatable()) return NO_SLOTS;
        int[] accessible = new int[slots()];
        for (int i = 0; i < accessible.length; i++) accessible[i] = i;
        return accessible;
    }

    @Override
    public boolean canInsertItem(int index, ItemStack stack, int side) {
        return index >= 0 && index < slots() && automatable() && isItemValidForSlot(index, stack);
    }

    @Override
    public boolean canExtractItem(int index, ItemStack stack, int side) {
        if (index < 0 || index >= slots() || !automatable()) return false;
        return switch (id) {
            case "interface" -> index < 9;
            case "disk_interface" -> index >= 3;
            default -> true;
        };
    }

    public void drop(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0
            || worldObj == null
            || worldObj.isRemote
            || yCoord < 0
            || worldObj.restoringBlockSnapshots
            || !worldObj.getGameRules()
                .getGameRuleBooleanValue("doTileDrops"))
            return;
        EntityItem item = new EntityItem(worldObj, xCoord + .5, yCoord + .5, zCoord + .5, stack);
        item.delayBeforeCanPickup = 10;
        worldObj.spawnEntityInWorld(item);
    }

    public void writeConfig(NBTTagCompound out) {
        RSNodeData.writeConfig(this, out);
    }

    public void readConfig(NBTTagCompound in) {
        RSNodeData.readConfig(this, in);
    }

    @Override
    public void writeToNBT(NBTTagCompound out) {
        super.writeToNBT(out);
        if (RSCrafting.host(this)) RSCrafting.save(this);
        RSNodeData.write(this, inventory, out);
    }

    @Override
    public void readFromNBT(NBTTagCompound in) {
        super.readFromNBT(in);
        initialize(in.getString("Device"));
        RSNodeData.read(this, inventory, in);
    }

    @Override
    public Packet getDescriptionPacket() {
        return new S35PacketUpdateTileEntity(xCoord, yCoord, zCoord, 0, RSNodeData.visuals(this));
    }

    @Override
    public void onDataPacket(NetworkManager net, S35PacketUpdateTileEntity pkt) {
        RSNodeData.applyVisuals(this, pkt.func_148857_g());
    }
}
