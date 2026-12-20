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
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.device.redstone.RedstoneDevices;
import li.cil.oc2.energy.Energy;
import li.cil.oc2.energy.EnergyTile;
import li.cil.oc2.ethernet.NetworkDevices;
import li.cil.oc2.inet.InternetGateway;
import li.cil.oc2.item.HardwareItem;
import li.cil.oc2.media.MediaImages;
import li.cil.oc2.projector.ProjectorDevices;
import li.cil.oc2.robot.RobotEntity;
import li.cil.oc2.serial.SerialDevices;
import li.cil.oc2.sound.MachineSounds;
import li.cil.oc2.storage.StorageDevices;

/** Shared persistent block state. Only the two removable drives expose a slot to automation. */
public class DeviceTile extends EnergyTile implements IInventory {

    private UUID id = UUID.randomUUID();
    private UUID owner;
    private MachineHost controller;
    private String kind = "";
    private int energy;
    private boolean active;
    private boolean initialized;
    private ItemStack medium;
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
        return DeviceBlock.facing(kind(), getBlockMetadata());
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
        controller = value;
    }

    public boolean active() {
        return active;
    }

    public void setActive(boolean value) {
        if (active == value) return;
        active = value;
        sync();
    }

    public void busChanged() {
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
        if (worldObj == null || worldObj.isRemote || isInvalid()) return;
        if (!initialized) {
            initialized = true;
            String actual = Content.id(getBlockType());
            if (!actual.isEmpty()) kind = actual;
            if (RedstoneDevices.provides(kind)) RedstoneDevices.refresh(this);
            if ("projector".equals(kind) && !ProjectorDevices.mounted(this)) {
                data.removeTag("projection");
                setActive(false);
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

    @Override
    public int getSizeInventory() {
        return "disk_drive".equals(kind()) || "flash_drive".equals(kind()) ? 1 : 0;
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return slot == 0 ? medium : null;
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
        return slot == 0 && switch (kind()) {
            case "disk_drive" -> "floppy".equals(Content.id(stack));
            case "flash_drive" -> "flash_memory".equals(Content.id(stack));
            default -> false;
        };
    }

    @Override
    public ItemStack decrStackSize(int slot, int count) {
        if (slot != 0 || medium == null || count <= 0) return null;
        ItemStack result = medium;
        setInventorySlotContents(0, null);
        return result;
    }

    @Override
    public ItemStack getStackInSlotOnClosing(int slot) {
        return decrStackSize(slot, 1);
    }

    @Override
    public void setInventorySlotContents(int slot, ItemStack stack) {
        if (slot != 0 || getSizeInventory() == 0 || stack == medium) return;
        if (stack != null && (!isItemValidForSlot(slot, stack) || stack.stackSize != 1)) return;
        boolean server = worldObj != null && !worldObj.isRemote;
        if (server && medium != null) StorageDevices.eject(this);
        medium = stack;
        active = stack != null;
        if (server) {
            if (controller != null) controller.machine()
                .mediaChanged(this);
            MachineSounds.media(this, active);
            sync();
        }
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
        if (!privateData.hasNoTags()) tag.setTag("Private", privateData.copy());
        if (medium != null) StorageDevices.beforeSave(this);
        if (medium != null) tag.setTag("Medium", medium.writeToNBT(new NBTTagCompound()));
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
    public void onDataPacket(NetworkManager network, S35PacketUpdateTileEntity packet) {
        NBTTagCompound view = packet.func_148857_g();
        data = view.getCompoundTag("Data");
        active = view.getBoolean("Active");
        kind = view.getString("Kind");
        worldObj.markBlockRangeForRenderUpdate(xCoord - 1, yCoord - 1, zCoord - 1, xCoord + 1, yCoord + 1, zCoord + 1);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public AxisAlignedBB getRenderBoundingBox() {
        int reach = switch (kind()) {
            case "network_connector" -> 32;
            case "projector" -> 17;
            case "charger" -> 1;
            default -> 0;
        };
        return AxisAlignedBB.getBoundingBox(xCoord, yCoord, zCoord, xCoord + 1, yCoord + 1, zCoord + 1)
            .expand(reach, reach, reach);
    }
}
