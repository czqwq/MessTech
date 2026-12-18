package com.appliedbotania.ae2;

import java.io.IOException;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.appliedbotania.BotaniaApplie;

import appeng.api.config.FuzzyMode;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAETagCompound;
import appeng.util.item.AEItemStack;
import appeng.util.item.AEStack;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;

/** All mana has the same identity. Only the quantity and AE bookkeeping travel over the wire. */
public final class ManaStack extends AEStack<ManaStack> {

    public ManaStack(long amount) {
        setStackSize(amount);
    }

    public void add(ManaStack other) {
        if (other == null) return;
        setUsedPercent(getUsedPercent() + other.getUsedPercent());
        incStackSize(other.getStackSize());
        incCountRequestable(other.getCountRequestable());
        setCountRequestableCrafts(getCountRequestableCrafts() + other.getCountRequestableCrafts());
        setCraftable(isCraftable() || other.isCraftable());
    }

    public ManaStack copy() {
        return new ManaStack(getStackSize()).setCraftable(isCraftable())
            .setCountRequestable(getCountRequestable())
            .setCountRequestableCrafts(getCountRequestableCrafts())
            .setUsedPercent(getUsedPercent());
    }

    public ManaStack empty() {
        return new ManaStack(0);
    }

    public boolean isSameType(ManaStack other) {
        return other != null;
    }

    public boolean isSameType(Object other) {
        return other instanceof ManaStack;
    }

    public boolean fuzzyComparison(Object other, FuzzyMode mode) {
        return isSameType(other);
    }

    public boolean equals(Object other) {
        return other instanceof ManaStack;
    }

    public int hashCode() {
        return 0x4d414e41;
    }

    public boolean isItem() {
        return false;
    }

    public boolean isFluid() {
        return false;
    }

    public StorageChannel getChannel() {
        return null;
    }

    public ManaStorageChannel getStackType() {
        return ManaStorageChannel.INSTANCE;
    }

    public int getAmountPerUnit() {
        return 1;
    }

    public String getModId() {
        return BotaniaApplie.ID;
    }

    public String getUnlocalizedName() {
        return "appliedbotania.mana";
    }

    public String getLocalizedName() {
        return StatCollector.translateToLocal(getUnlocalizedName());
    }

    public String getDisplayName() {
        return getLocalizedName();
    }

    public void setTagCompound(NBTTagCompound tag) {}

    public IAETagCompound getTagCompound() {
        return null;
    }

    public boolean hasTagCompound() {
        return false;
    }

    public ItemStack getItemStackForNEI() {
        return new ItemStack(BotaniaApplie.packet);
    }

    public void writeToNBT(NBTTagCompound tag) {
        tag.setLong("mana", getStackSize());
        tag.setFloat("usedPercent", getUsedPercent());
        tag.setLong("requestable", getCountRequestable());
        tag.setLong("crafts", getCountRequestableCrafts());
        tag.setBoolean("craftable", isCraftable());
    }

    public void writeToPacket(ByteBuf out) {
        out.writeLong(getStackSize())
            .writeLong(getCountRequestable())
            .writeLong(getCountRequestableCrafts())
            .writeBoolean(isCraftable())
            .writeFloat(getUsedPercent());
    }

    public void writeToPacket(ByteBuf out, Object key) throws IOException {
        writeToPacket(out);
    }

    public void readFromPacket(ByteBuf in, Object key) throws IOException {
        setStackSize(in.readLong());
        setCountRequestable(in.readLong());
        setCountRequestableCrafts(in.readLong());
        setCraftable(in.readBoolean());
        setUsedPercent(in.readFloat());
    }

    protected void writeIdentity(ByteBuf out) {}

    protected void readNBT(ByteBuf in) {}

    @SideOnly(Side.CLIENT)
    public void drawInGui(Minecraft mc, int x, int y) {
        RenderItem.getInstance()
            .renderItemAndEffectIntoGUI(mc.fontRenderer, mc.getTextureManager(), getItemStackForNEI(), x, y);
    }

    @SideOnly(Side.CLIENT)
    public void drawOnBlockFace(World world) {
        AEItemStack.create(getItemStackForNEI())
            .drawOnBlockFace(world);
    }
}
