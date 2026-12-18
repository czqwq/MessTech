package com.appliedbotania.ae2;

import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.StatCollector;

import com.appliedbotania.BotaniaApplie;

import appeng.api.storage.data.IAEStackType;
import appeng.api.storage.data.IItemList;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.objects.ObjectLongPair;
import vazkii.botania.api.mana.ICreativeManaProvider;
import vazkii.botania.api.mana.IManaItem;
import vazkii.botania.common.block.tile.mana.TilePool;
import vazkii.botania.common.item.ItemManaMirror;

public final class ManaStorageChannel implements IAEStackType<ManaStack> {

    public static final ManaStorageChannel INSTANCE = new ManaStorageChannel();
    public static final int PER_BYTE = 500;

    private ManaStorageChannel() {}

    public String getId() {
        return "appliedbotania_mana";
    }

    public String getDisplayName() {
        return StatCollector.translateToLocal("appliedbotania.mana");
    }

    public String getDisplayUnit() {
        return getDisplayName();
    }

    public net.minecraft.util.EnumChatFormatting getColorDefinition() {
        return net.minecraft.util.EnumChatFormatting.AQUA;
    }

    public int getAmountPerUnit() {
        return 1;
    }

    public int getAmountPerByte() {
        return PER_BYTE;
    }

    public ManaStack getTestStack() {
        return new ManaStack(1);
    }

    public IItemList<ManaStack> createList() {
        return new ManaList();
    }

    public ManaStack loadStackFromNBT(NBTTagCompound tag) {
        return new ManaStack(tag.getLong("mana")).setCountRequestable(tag.getLong("requestable"))
            .setCountRequestableCrafts(tag.getLong("crafts"))
            .setCraftable(tag.getBoolean("craftable"))
            .setUsedPercent(tag.getFloat("usedPercent"));
    }

    public ManaStack loadStackFromByte(ByteBuf in) {
        return new ManaStack(in.readLong()).setCountRequestable(in.readLong())
            .setCountRequestableCrafts(in.readLong())
            .setCraftable(in.readBoolean())
            .setUsedPercent(in.readFloat());
    }

    public ManaStack convertStackFromItem(ItemStack item) {
        return item.getItem() == BotaniaApplie.packet ? new ManaStack(item.stackSize) : null;
    }

    public boolean isContainerItemForType(ItemStack stack) {
        return stack != null && stack.stackSize == 1
            && stack.getItem() instanceof IManaItem
            && !(stack.getItem() instanceof ItemManaMirror)
            && !(stack.getItem() instanceof ICreativeManaProvider creative && creative.isCreative(stack));
    }

    // A terminal acts like a pool. Supply the correct direction even for items that inspect the pool.
    private boolean allows(ItemStack stack, boolean fill) {
        if (!isContainerItemForType(stack)) return false;
        IManaItem item = (IManaItem) stack.getItem();
        TilePool pool = new TilePool() {

            @Override
            public boolean isOutputtingPower() {
                return fill;
            }
        };
        try {
            return fill ? item.canReceiveManaFromPool(stack, pool)
                : !item.isNoExport(stack) && item.canExportManaToPool(stack, pool);
        } catch (RuntimeException unsupported) {
            // A third-party item may require a real, placed pool.
            return false;
        }
    }

    public ManaStack getStackFromContainerItem(ItemStack stack) {
        if (!allows(stack, false)) return null;
        IManaItem item = (IManaItem) stack.getItem();
        int mana = item.getMana(stack);
        return mana > 0 ? new ManaStack(mana) : null;
    }

    public long getContainerItemCapacity(ItemStack stack, ManaStack mana) {
        return allows(stack, true) ? ((IManaItem) stack.getItem()).getMaxMana(stack) : 0;
    }

    public ObjectLongPair<ItemStack> drainStackFromContainer(ItemStack stack, ManaStack mana) {
        return transfer(stack, mana.getStackSize(), false);
    }

    public ObjectLongPair<ItemStack> fillContainer(ItemStack stack, ManaStack mana) {
        return transfer(stack, mana.getStackSize(), true);
    }

    public ItemStack clearFilledContainer(ItemStack stack) {
        return transfer(stack, Integer.MAX_VALUE, false).left();
    }

    // AE calls the same routines for simulation and commit. Never write through to its input.
    private ObjectLongPair<ItemStack> transfer(ItemStack stack, long requested, boolean fill) {
        ItemStack result = stack.copy();
        if (requested <= 0 || !allows(result, fill)) return ObjectLongPair.of(result, 0L);
        IManaItem item = (IManaItem) result.getItem();
        int before = item.getMana(result);
        long limit = fill ? (long) item.getMaxMana(result) - before : before;
        int amount = (int) Math.min(requested, Math.max(0, limit));
        if (amount > 0) item.addMana(result, fill ? amount : -amount);
        long changed = ((long) item.getMana(result) - before) * (fill ? 1 : -1);
        if (changed <= 0 || changed > amount) return ObjectLongPair.of(stack.copy(), 0L);
        return ObjectLongPair.of(result, changed);
    }

    @SideOnly(Side.CLIENT)
    public ResourceLocation getButtonTexture() {
        return TextureMap.locationItemsTexture;
    }

    @SideOnly(Side.CLIENT)
    public IIcon getButtonIcon() {
        return BotaniaApplie.packet.getIconFromDamage(0);
    }
}
