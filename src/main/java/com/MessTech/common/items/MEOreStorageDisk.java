package com.MessTech.common.items;

import java.util.List;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.util.StatCollector;

import appeng.api.config.FuzzyMode;
import appeng.api.implementations.items.IStorageCell;
import appeng.items.contents.CellConfig;
import appeng.items.contents.CellUpgrades;
import appeng.tile.inventory.IAEStackInventory;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Ore-dictionary-filtered ME storage disk variants. */
public final class MEOreStorageDisk extends Item implements IStorageCell {

    public static final int TYPE_COUNT = 9;
    static final int MAX_TYPES = Integer.MAX_VALUE;
    private static final String[] GENERAL_INCLUDES = { "ore", "rawOre", "crushed", "dustImpure", "dustPure" };
    private static final String[][] INCLUDES = { GENERAL_INCLUDES, { "ore", "rawOre" }, { "crushed" },
        { "crushedPurified" }, { "crushedCentrifuged" }, { "dustImpure" }, { "dustPure" }, { "gem" }, { "dust" } };
    private static final String[][] EXCLUDES = { {}, {}, { "crushedPurified", "crushedCentrifuged" }, {}, {}, {}, {},
        {}, { "dustImpure", "dustPure" } };
    private IIcon[] icons;

    public MEOreStorageDisk() {
        setUnlocalizedName("messtech.meOreStorageDisk");
        setTextureName("messtech:me_ore_storage_disk");
        setHasSubtypes(true);
        setMaxDamage(0);
        setMaxStackSize(1);
        setCreativeTab(CreativeTabs.tabMisc);
    }

    private static String joined(String[][] values, int meta) {
        int index = Math.max(0, Math.min(TYPE_COUNT - 1, meta));
        return String.join(" | ", values[index]);
    }

    static boolean allows(int meta, String name) {
        // Check the more specific prefixes before their parent groups.
        int group;
        if (name.startsWith("ore") || name.startsWith("rawOre")) group = 1;
        else if (name.startsWith("crushedPurified")) group = 3;
        else if (name.startsWith("crushedCentrifuged")) group = 4;
        else if (name.startsWith("crushed")) group = 2;
        else if (name.startsWith("dustImpure")) group = 5;
        else if (name.startsWith("dustPure")) group = 6;
        else if (name.startsWith("gem")) group = 7;
        else if (name.startsWith("dust")) group = 8;
        else return false;
        return meta == group || (meta == 0 && group <= 6);
    }

    @Override
    public String getUnlocalizedName(ItemStack stack) {
        return "item.messtech.meOreStorageDisk." + Math.max(0, Math.min(TYPE_COUNT - 1, stack.getItemDamage()));
    }

    @Override
    public int getTotalTypes(ItemStack cellItem) {
        return MAX_TYPES;
    }

    @Override
    public int getBytes(ItemStack cellItem) {
        return Integer.MAX_VALUE;
    }

    @Override
    public long getBytesLong(ItemStack cellItem) {
        return Long.MAX_VALUE / 8 + 1;
    }

    @Override
    public int BytePerType(ItemStack cellItem) {
        return getBytesPerType(cellItem);
    }

    @Override
    public int getBytesPerType(ItemStack cellItem) {
        return 1;
    }

    @Override
    public boolean storableInStorageCell() {
        return false;
    }

    @Override
    public boolean isStorageCell(ItemStack stack) {
        // Only our registered handler can open this cell. AE2's default handler stores contents on the item.
        return false;
    }

    @Override
    public double getIdleDrain() {
        return 0;
    }

    @Override
    public boolean isEditable(ItemStack stack) {
        return false;
    }

    @Override
    public IInventory getUpgradesInventory(ItemStack stack) {
        return new CellUpgrades(stack, 0);
    }

    @Override
    public IAEStackInventory getConfigAEInventory(ItemStack stack) {
        return new CellConfig(stack.copy());
    }

    @Override
    public FuzzyMode getFuzzyMode(ItemStack stack) {
        return FuzzyMode.IGNORE_ALL;
    }

    @Override
    public void setFuzzyMode(ItemStack stack, FuzzyMode mode) {}

    @Override
    @SideOnly(Side.CLIENT)
    public void getSubItems(Item item, CreativeTabs tab, List<ItemStack> items) {
        for (int meta = 0; meta < TYPE_COUNT; meta++) items.add(new ItemStack(this, 1, meta));
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister register) {
        icons = new IIcon[TYPE_COUNT];
        for (int meta = 0; meta < TYPE_COUNT; meta++) {
            icons[meta] = register.registerIcon("messtech:me_ore_storage_disk_" + meta);
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getIconFromDamage(int damage) {
        if (icons == null) return itemIcon;
        return icons[Math.max(0, Math.min(TYPE_COUNT - 1, damage))];
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> lines, boolean displayMoreInfo) {
        String id = MTDiskSavedData.uuid(stack);
        if (!id.isEmpty()) lines.add(id);
        String includes = joined(INCLUDES, stack.getItemDamage());
        if (!includes.isEmpty()) {
            lines.add(StatCollector.translateToLocal("item.messtech.meOreStorageDisk.tooltip.include") + ": ");
            lines.add(includes);
        }
        String excludes = joined(EXCLUDES, stack.getItemDamage());
        if (!excludes.isEmpty()) {
            lines.add(StatCollector.translateToLocal("item.messtech.meOreStorageDisk.tooltip.exclude") + ": ");
            lines.add(excludes);
        }
    }
}
