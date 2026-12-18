package com.colossalchest2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

public class MiniTile extends TileEntity implements IInventory {

    boolean swapping, creativeBreak;
    private String customName = "";

    private final ItemStack[] items = new ItemStack[5];

    public int getSizeInventory() {
        return 5;
    }

    public ItemStack getStackInSlot(int i) {
        return items[i];
    }

    public ItemStack decrStackSize(int i, int n) {
        ItemStack s = items[i];
        if (s == null || n <= 0) return null;
        if (s.stackSize <= n) {
            items[i] = null;
            markDirty();
            return s;
        }
        ItemStack r = s.splitStack(n);
        if (s.stackSize == 0) items[i] = null;
        markDirty();
        return r;
    }

    public ItemStack getStackInSlotOnClosing(int i) {
        ItemStack s = items[i];
        items[i] = null;
        return s;
    }

    public void setInventorySlotContents(int i, ItemStack s) {
        items[i] = s;
        markDirty();
    }

    public String getInventoryName() {
        return hasCustomInventoryName() ? customName : "container.colossalchests2.uncolossal_chest";
    }

    public boolean hasCustomInventoryName() {
        return !customName.isEmpty();
    }

    public void setName(String name) {
        customName = name;
        markDirty();
        worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
    }

    @Override
    public net.minecraft.network.Packet getDescriptionPacket() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("CustomName", customName);
        tag.setInteger("viewers", viewers);
        return new net.minecraft.network.play.server.S35PacketUpdateTileEntity(xCoord, yCoord, zCoord, 0, tag);
    }

    @Override
    public void onDataPacket(net.minecraft.network.NetworkManager manager,
        net.minecraft.network.play.server.S35PacketUpdateTileEntity packet) {
        NBTTagCompound tag = packet.func_148857_g();
        customName = tag.getString("CustomName");
        viewers = tag.getInteger("viewers");
    }

    public int getInventoryStackLimit() {
        return 64;
    }

    public boolean isUseableByPlayer(EntityPlayer p) {
        return !isInvalid() && worldObj.getTileEntity(xCoord, yCoord, zCoord) == this
            && p.getDistanceSq(xCoord + .5, yCoord + .5, zCoord + .5) < 64;
    }

    private int viewers;
    public float lid, lastLid;

    public void openInventory() {
        view(1);
    }

    public void closeInventory() {
        view(-1);
    }

    private void view(int delta) {
        if (worldObj.isRemote || isInvalid()) return;
        viewers = Math.max(0, viewers + delta);
        worldObj.addBlockEvent(xCoord, yCoord, zCoord, getBlockType(), 1, viewers);
        if (viewers == 0 || viewers == 1 && delta > 0)
            ChestSounds.play(worldObj, xCoord, yCoord, zCoord, 1, viewers > 0);
    }

    @Override
    public boolean receiveClientEvent(int id, int value) {
        if (id != 1) return super.receiveClientEvent(id, value);
        if (worldObj.isRemote) viewers = value;
        return true;
    }

    @Override
    public void updateEntity() {
        lastLid = lid;
        lid = Math.max(0, Math.min(1, lid + (viewers > 0 ? .1f : -.1f)));
    }

    public boolean isItemValidForSlot(int i, ItemStack s) {
        return true;
    }

    public void readFromNBT(NBTTagCompound t) {
        super.readFromNBT(t);
        customName = t.getString("CustomName");
        for (int i = 0; i < items.length; i++) items[i] = com.colossalchest2.storage.Stacks.get(t, "item" + i);
    }

    public void writeToNBT(NBTTagCompound t) {
        super.writeToNBT(t);
        if (hasCustomInventoryName()) t.setString("CustomName", customName);
        for (int i = 0; i < items.length; i++) com.colossalchest2.storage.Stacks.put(t, "item" + i, items[i]);
    }
}
