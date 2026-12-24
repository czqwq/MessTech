/* SPDX-License-Identifier: MIT */

package li.cil.oc2.block;

import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.bus.DeviceBus;
import li.cil.oc2.device.redstone.RedstoneDevices;
import li.cil.oc2.energy.Energy;
import li.cil.oc2.energy.EnergyTile;
import li.cil.oc2.entity.CatBehavior;
import li.cil.oc2.ethernet.NetworkDevices;
import li.cil.oc2.inet.InternetGateway;
import li.cil.oc2.integration.oc.TransposerRate;
import li.cil.oc2.item.HardwareItem;
import li.cil.oc2.media.MediaImages;
import li.cil.oc2.projector.ProjectorDevices;
import li.cil.oc2.robot.RobotEntity;
import li.cil.oc2.serial.SerialDevices;
import li.cil.oc2.sound.MachineSounds;
import li.cil.oc2.storage.StorageDevices;

/** Shared persistent block state. The two removable drives each have a separate medium slot. */
public class DeviceTile extends EnergyTile implements IInventory {

    private UUID id = UUID.randomUUID();
    private UUID owner;
    private MachineHost controller;
    private String kind = "";
    private int energy;
    private boolean active;
    private boolean initialized;
    private boolean lampPending;
    private ItemStack medium;
    private IInventory driveInventory;
    private NBTTagCompound data = new NBTTagCompound();
    private NBTTagCompound privateData = new NBTTagCompound();

    public DeviceTile() {}

    DeviceTile(String kind) {
        this.kind = kind;
    }

    @Override
    public boolean shouldRefresh(Block oldBlock, Block newBlock, int oldMeta, int newMeta, World world, int x, int y,
        int z) {
        return oldBlock != newBlock;
    }

    public String kind() {
        if (kind.isEmpty() && worldObj != null) kind = Content.id(getBlockType());
        return kind;
    }

    public ForgeDirection facing() {
        return DeviceOrientation.facing(kind(), getBlockMetadata());
    }

    public boolean keyboardBlocked() {
        return worldObj != null && "keyboard".equals(kind())
            && CatBehavior.isCatSittingAt(worldObj, xCoord, yCoord, zCoord);
    }

    public UUID owner() {
        return owner;
    }

    public UUID deviceId() {
        return id;
    }

    public NBTTagCompound data() {
        return data;
    }

    public NBTTagCompound privateData() {
        return privateData;
    }

    public MachineHost controller() {
        return controller;
    }

    public void setController(MachineHost value) {
        if (controller != null && controller != value) DeviceBus.elementChanged(this);
        controller = value;
    }

    public boolean active() {
        return active;
    }

    public void setActive(boolean value) {
        if (active == value) return;
        active = value;
        updateLamp();
        sync();
    }

    private void updateLamp() {
        if ("projector".equals(kind) && worldObj != null
            && !isInvalid()
            && worldObj.blockExists(xCoord, yCoord, zCoord)) {
            // Vanilla defers relighting until the surrounding chunks are present.
            lampPending = !worldObj.updateLightByType(EnumSkyBlock.Block, xCoord, yCoord, zCoord);
        }
    }

    public void busChanged() {
        if (worldObj != null && !worldObj.isRemote) DeviceBus.elementChanged(this);
        if (controller != null) controller.state()
            .busChanged();
        if (this instanceof MachineHost host) host.state()
            .busChanged();
    }

    public boolean canUse(EntityPlayer player) {
        return worldObj != null && !isInvalid()
            && player != null
            && worldObj == player.worldObj
            && player.getDistanceSq(xCoord + 0.5, yCoord + 0.5, zCoord + 0.5) <= 64
            && worldObj.blockExists(xCoord, yCoord, zCoord)
            && worldObj.getTileEntity(xCoord, yCoord, zCoord) == this
            && (worldObj.isRemote || RobotEntity.canOperate(owner, player));
    }

    protected void placed(EntityPlayer player, ItemStack stack) {
        owner = player == null ? null : RobotEntity.placingOwner(player);
        if (stack.hasTagCompound()) {
            NBTTagCompound tag = stack.getTagCompound();
            if (!(this instanceof MachineHost))
                energy = Math.max(0, Math.min(energyCapacity(), tag.getInteger("Energy")));
            if ("transposer".equals(kind())) TransposerRate.copy(tag, privateData);
            if ("transposer".equals(kind()) && tag.hasKey("transposerFluid", 10)) {
                privateData.setTag(
                    "transposerFluid",
                    tag.getCompoundTag("transposerFluid")
                        .copy());
            }
            if ("transposer".equals(kind()) && tag.hasKey("transposerItems", 9)) {
                privateData.setTag(
                    "transposerItems",
                    tag.getTagList("transposerItems", 10)
                        .copy());
            }
        }
        sync();
    }

    protected void writePortable(NBTTagCompound tag) {
        if (energy > 0) tag.setInteger("Energy", energy);
        if ("transposer".equals(kind())) TransposerRate.copy(privateData, tag);
        if ("transposer".equals(kind()) && privateData.hasKey("transposerFluid", 10)) {
            tag.setTag(
                "transposerFluid",
                privateData.getCompoundTag("transposerFluid")
                    .copy());
        }
        if ("transposer".equals(kind()) && privateData.hasKey("transposerItems", 9)) {
            tag.setTag(
                "transposerItems",
                privateData.getTagList("transposerItems", 10)
                    .copy());
        }
    }

    @Override
    public int energy() {
        return energy;
    }

    @Override
    public int energyCapacity() {
        return switch (kind()) {
            case "charger" -> Config.chargerEnergyStorage;
            case "projector" -> Config.projectorEnergyStorage;
            case "internet_gateway" -> Config.internetGatewayEnergyStorage;
            default -> 0;
        };
    }

    @Override
    public int receiveEnergy(int amount, boolean simulate) {
        if (amount <= 0 || !Config.useEnergy) return 0;
        int taken = Math.min(amount, energyCapacity() - energy);
        if (taken > 0 && !simulate) {
            energy += taken;
            markDirty();
        }
        return taken;
    }

    @Override
    public boolean consumeEnergy(int amount, boolean simulate) {
        if (amount < 0) return false;
        if (amount == 0 || !Config.useEnergy || energyCapacity() <= 0) return true;
        if (amount > energy) return false;
        if (!simulate) {
            energy -= amount;
            markDirty();
        }
        return true;
    }

    @Override
    public void updateEntity() {
        super.updateEntity();
        if (worldObj == null || isInvalid()) return;
        if (lampPending && (worldObj.getTotalWorldTime() + xCoord + zCoord) % 20L == 0) updateLamp();
        if (worldObj.isRemote) return;
        if (!initialized) {
            initialized = true;
            String actual = Content.id(getBlockType());
            if (!actual.isEmpty()) kind = actual;
            if (RedstoneDevices.provides(kind)) RedstoneDevices.refresh(this);
            if ("projector".equals(kind) && !ProjectorDevices.mounted(this)) {
                data.removeTag("projection");
                setActive(false);
                updateLamp();
            }
        }
        switch (kind) {
            case "charger", "creative_energy" -> Energy.tick(this);
            case "network_connector" -> NetworkDevices.tick(this);
            case "internet_gateway" -> InternetGateway.tick(this);
            case "terminal" -> SerialDevices.tick(this);
        }
    }

    protected void detach() {
        if (worldObj == null || worldObj.isRemote) return;
        initialized = false;
        busChanged();
        controller = null;
        switch (kind) {
            case "terminal" -> SerialDevices.unload(this);
            case "network_connector" -> NetworkDevices.unload(this);
            case "internet_gateway" -> InternetGateway.unload(this);
            case "disk_drive", "flash_drive" -> StorageDevices.eject(this);
        }
    }

    @Override
    public void invalidate() {
        detach();
        super.invalidate();
    }

    @Override
    public void onChunkUnload() {
        // A disappearing mapped device is not a request by the player to eject or reset it.
        if (controller != null) controller.machine()
            .peripheralUnloaded(this);
        detach();
        super.onChunkUnload();
    }

    @Override
    public void markDirty() {
        // Vanilla also walks comparator neighbors, which can load new chunks on a border.
        if (worldObj != null && !worldObj.isRemote && !isInvalid()) {
            worldObj.markTileEntityChunkModified(xCoord, yCoord, zCoord, this);
        }
    }

    public void sync() {
        markDirty();
        if (worldObj != null && !worldObj.isRemote && !isInvalid()) worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
    }

    public final boolean isDrive() {
        return "disk_drive".equals(kind()) || "flash_drive".equals(kind());
    }

    /** The public inventory has no caller identity, even when a player placed the hopper. */
    protected final boolean allowsExternalInventory() {
        return !Config.ownerOnly && worldObj != null
            && !worldObj.isRemote
            && !isInvalid()
            && !worldObj.captureBlockSnapshots
            && !worldObj.restoringBlockSnapshots
            && worldObj.blockExists(xCoord, yCoord, zCoord)
            && worldObj.getTileEntity(xCoord, yCoord, zCoord) == this;
    }

    /** Internal drive slot for mounting, harvesting and interactions that have already checked the owner. */
    public final IInventory driveInventory() {
        if (!isDrive()) throw new IllegalStateException("Not a removable drive");
        if (driveInventory == null) driveInventory = new DriveInventory();
        return driveInventory;
    }

    @Override
    public int getSizeInventory() {
        return isDrive() && allowsExternalInventory() ? 1 : 0;
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return slot == 0 && getSizeInventory() > 0 ? medium : null;
    }

    @Override
    public int getInventoryStackLimit() {
        return 1;
    }

    @Override
    public String getInventoryName() {
        return "tile.oc2." + kind() + ".name";
    }

    @Override
    public boolean hasCustomInventoryName() {
        return false;
    }

    @Override
    public boolean isUseableByPlayer(EntityPlayer player) {
        return canUse(player);
    }

    @Override
    public void openInventory() {}

    @Override
    public void closeInventory() {}

    @Override
    public boolean isItemValidForSlot(int slot, ItemStack stack) {
        return getSizeInventory() > 0 && driveInventory().isItemValidForSlot(slot, stack);
    }

    @Override
    public ItemStack decrStackSize(int slot, int count) {
        return getSizeInventory() > 0 ? driveInventory().decrStackSize(slot, count) : null;
    }

    /** The world has already removed this drive. Preserve the actual item even if the last write failed. */
    ItemStack removeMediumOnBreak() {
        if (medium == null) return null;
        StorageDevices.eject(this);
        return driveInventory().decrStackSize(0, 1);
    }

    @Override
    public ItemStack getStackInSlotOnClosing(int slot) {
        return decrStackSize(slot, 1);
    }

    @Override
    public void setInventorySlotContents(int slot, ItemStack stack) {
        if (getSizeInventory() > 0) driveInventory().setInventorySlotContents(slot, stack);
    }

    private void replaceMedium(ItemStack stack) {
        if (stack == medium) return;
        boolean server = worldObj != null && !worldObj.isRemote;
        boolean eject = medium != null;
        if (server && eject) {
            if (!StorageDevices.prepareRemoval(this)) return;
            StorageDevices.eject(this);
        }
        medium = stack;
        active = stack != null;
        if (server) {
            StorageDevices.mediumChanged(this);
            if (controller != null) controller.machine()
                .mediaChanged(this);
            if (eject) MachineSounds.media(this, false);
            if (active) MachineSounds.media(this, true);
            sync();
        }
    }

    private final class DriveInventory implements IInventory {

        @Override
        public int getSizeInventory() {
            return 1;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slot == 0 ? medium : null;
        }

        @Override
        public boolean isItemValidForSlot(int slot, ItemStack stack) {
            return slot == 0 && stack != null && stack.stackSize > 0 && switch (kind()) {
                case "disk_drive" -> "floppy".equals(Content.id(stack));
                case "flash_drive" -> "flash_memory".equals(Content.id(stack));
                default -> false;
            };
        }

        @Override
        public ItemStack decrStackSize(int slot, int count) {
            if (slot != 0 || medium == null || count <= 0) return null;
            ItemStack result = medium;
            replaceMedium(null);
            // A failed flush leaves the disk in the drive. Never also give a copy to the extractor.
            return medium == null ? result : null;
        }

        @Override
        public ItemStack getStackInSlotOnClosing(int slot) {
            return decrStackSize(slot, 1);
        }

        @Override
        public void setInventorySlotContents(int slot, ItemStack stack) {
            if (slot != 0 || stack != null && (stack.stackSize != 1 || !isItemValidForSlot(slot, stack))) return;
            replaceMedium(stack);
        }

        @Override
        public int getInventoryStackLimit() {
            return 1;
        }

        @Override
        public String getInventoryName() {
            return DeviceTile.this.getInventoryName();
        }

        @Override
        public boolean hasCustomInventoryName() {
            return false;
        }

        @Override
        public boolean isUseableByPlayer(EntityPlayer player) {
            return canUse(player);
        }

        @Override
        public void markDirty() {
            DeviceTile.this.markDirty();
        }

        @Override
        public void openInventory() {}

        @Override
        public void closeInventory() {}
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        tag.setString("Kind", kind());
        tag.setLong("DeviceMost", id.getMostSignificantBits());
        tag.setLong("DeviceLeast", id.getLeastSignificantBits());
        if (owner != null) {
            tag.setLong("OwnerMost", owner.getMostSignificantBits());
            tag.setLong("OwnerLeast", owner.getLeastSignificantBits());
        }
        tag.setInteger("Energy", energy);
        NBTTagCompound copy = (NBTTagCompound) data.copy();
        copy.removeTag("projection");
        copy.removeTag("oc2Error");
        if (!copy.hasNoTags()) tag.setTag("Data", copy);
        // A newly inserted disk may acquire a storage ID or a rejection status during this save.
        if (medium != null) StorageDevices.beforeSave(this);
        if (!privateData.hasNoTags()) tag.setTag("Private", privateData.copy());
        else tag.removeTag("Private");
        if (medium != null) tag.setTag("Medium", medium.writeToNBT(new NBTTagCompound()));
        else tag.removeTag("Medium");
        if ("terminal".equals(kind)) SerialDevices.write(this, tag);
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        kind = tag.getString("Kind");
        if (tag.hasKey("DeviceMost")) id = new UUID(tag.getLong("DeviceMost"), tag.getLong("DeviceLeast"));
        owner = tag.hasKey("OwnerMost") ? new UUID(tag.getLong("OwnerMost"), tag.getLong("OwnerLeast")) : null;
        energy = Math.max(0, Math.min(energyCapacity(), tag.getInteger("Energy")));
        data = tag.getCompoundTag("Data");
        privateData = tag.getCompoundTag("Private");
        medium = tag.hasKey("Medium", 10) ? ItemStack.loadItemStackFromNBT(tag.getCompoundTag("Medium")) : null;
        active = medium != null;
        initialized = false;
        if ("terminal".equals(kind) || tag.hasKey("oc2Serial", 10)) SerialDevices.read(this, tag);
    }

    @Override
    public Packet getDescriptionPacket() {
        // Never send machine snapshots, drive references, inventories or file data in a chunk description.
        NBTTagCompound view = new NBTTagCompound();
        NBTTagCompound visible = (NBTTagCompound) data.copy();
        if (medium != null) {
            visible.setInteger(
                "oc2MediaTint",
                HardwareItem.mediaTint(Content.id(medium), MediaImages.describeLocal(Content.image(medium))));
        }
        view.setTag("Data", visible);
        view.setBoolean("Active", active);
        view.setString("Kind", kind());
        return new S35PacketUpdateTileEntity(xCoord, yCoord, zCoord, 1, view);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void onDataPacket(NetworkManager network, S35PacketUpdateTileEntity packet) {
        NBTTagCompound view = packet.func_148857_g();
        data = view.getCompoundTag("Data");
        boolean oldActive = active;
        active = view.getBoolean("Active");
        kind = view.getString("Kind");
        if (!initialized || oldActive != active) updateLamp();
        initialized = true;
        worldObj.markBlockRangeForRenderUpdate(xCoord - 1, yCoord - 1, zCoord - 1, xCoord + 1, yCoord + 1, zCoord + 1);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public double getMaxRenderDistanceSquared() {
        if (!"network_connector".equals(kind())) return super.getMaxRenderDistanceSquared();
        double distance = NetworkDevices.MAX_CABLE_DISTANCE + NetworkDevices.CABLE_RENDER_DISTANCE;
        return distance * distance;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public AxisAlignedBB getRenderBoundingBox() {
        int reach = switch (kind()) {
            case "network_connector" -> NetworkDevices.MAX_CABLE_DISTANCE;
            case "projector" -> 17;
            case "charger" -> 1;
            default -> 0;
        };
        return AxisAlignedBB.getBoundingBox(xCoord, yCoord, zCoord, xCoord + 1, yCoord + 1, zCoord + 1)
            .expand(reach, reach, reach);
    }
}
