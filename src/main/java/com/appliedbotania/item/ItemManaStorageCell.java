package com.appliedbotania.item;

import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;

import com.appliedbotania.ae2.ManaStorageChannel;

import appeng.api.config.FuzzyMode;
import appeng.api.storage.ICellWorkbenchItem;
import appeng.items.contents.CellConfig;
import appeng.parts.automation.StackUpgradeInventory;
import appeng.tile.inventory.IAEStackInventory;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public final class ItemManaStorageCell extends Item implements ICellWorkbenchItem {

    private static final int SLOTS = 5;
    public final long capacity;
    public final double drain;

    public ItemManaStorageCell(long bytes, double drain) {
        setMaxStackSize(1);
        this.capacity = bytes * ManaStorageChannel.PER_BYTE;
        this.drain = drain;
    }

    public long stored(ItemStack cell) {
        if (!cell.hasTagCompound()) return 0;
        return Math.max(
            0,
            Math.min(
                capacity,
                cell.getTagCompound()
                    .getCompoundTag("#0")
                    .getLong("mana")));
    }

    public void store(ItemStack cell, long amount) {
        if (!cell.hasTagCompound()) cell.setTagCompound(new NBTTagCompound());
        NBTTagCompound tag = cell.getTagCompound();
        if (amount == 0) {
            tag.removeTag("#0");
            tag.removeTag("@0");
            tag.removeTag("it");
            tag.removeTag("ic");
            return;
        }
        NBTTagCompound data = new NBTTagCompound();
        data.setLong("mana", amount);
        tag.setTag("#0", data);
        tag.setLong("@0", amount);
        tag.setLong("ic", amount);
        tag.setShort("it", (short) 1);
    }

    public boolean isEditable(ItemStack stack) {
        return true;
    }

    public ManaStorageChannel getStackType() {
        return ManaStorageChannel.INSTANCE;
    }

    public IAEStackInventory getConfigAEInventory(ItemStack stack) {
        return new CellConfig(stack);
    }

    public FuzzyMode getFuzzyMode(ItemStack stack) {
        return FuzzyMode.IGNORE_ALL;
    }

    public void setFuzzyMode(ItemStack stack, FuzzyMode mode) {}

    public IInventory getUpgradesInventory(ItemStack stack) {
        return new Cards(stack);
    }

    private static final class Cards extends StackUpgradeInventory {

        private final ItemStack cell;

        Cards(ItemStack cell) {
            super(cell, null, SLOTS);
            this.cell = cell;
            readFromNBT(cell.getTagCompound(), "upgrades");
        }

        public boolean isItemValidForSlot(int slot, ItemStack stack) {
            return stack != null && stack.getItem() instanceof ItemManaCard card && card.rate > 0;
        }

        public int getMaxInstalled(appeng.api.config.Upgrades upgrade) {
            return 0;
        }

        public void markDirty() {
            writeToNBT(cell, "upgrades");
        }
    }

    public int rate(ItemStack stack, List<String> lines) {
        if (!stack.hasTagCompound() || !stack.getTagCompound()
            .hasKey("upgrades")) return 0;
        int count = 0, rate = 0;
        IInventory cards = getUpgradesInventory(stack);
        for (int i = 0; i < SLOTS; i++) {
            ItemStack installed = cards.getStackInSlot(i);
            if (installed != null && installed.getItem() instanceof ItemManaCard card && card.rate > 0) {
                count++;
                rate += card.rate;
            }
        }
        if (lines != null && count > 0) {
            lines.add(
                StatCollector.translateToLocalFormatted("appliedbotania.tooltip.mana_card_installed", count, SLOTS));
            lines.add(StatCollector.translateToLocalFormatted("appliedbotania.tooltip.mana_card_gen", rate));
        }
        return rate;
    }

    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
        long amount = stored(stack);
        int perByte = ManaStorageChannel.PER_BYTE;
        lines.add(
            StatCollector.translateToLocalFormatted(
                "appliedbotania.tooltip.bytes_used",
                (amount + perByte - 1) / perByte,
                capacity / perByte));
        lines.add(StatCollector.translateToLocalFormatted("appliedbotania.tooltip.stored_mana", amount));
        rate(stack, lines);
    }
}
