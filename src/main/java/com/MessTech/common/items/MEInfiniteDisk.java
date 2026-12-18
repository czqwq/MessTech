package com.MessTech.common.items;

import java.util.List;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;

import appeng.api.AEApi;
import appeng.api.config.FuzzyMode;
import appeng.api.implementations.items.IStorageCell;
import appeng.api.storage.ICellInventoryHandler;
import appeng.api.storage.IMEInventoryHandler;
import appeng.api.storage.ISaveProvider;
import appeng.api.storage.data.IAEStackType;
import appeng.core.features.AEFeature;
import appeng.items.AEBaseItem;
import appeng.items.contents.CellConfig;
import appeng.items.contents.CellUpgrades;
import appeng.tile.inventory.IAEStackInventory;
import appeng.util.item.AEFluidStackType;
import appeng.util.item.AEItemStackType;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** UUID-backed, unbounded ME disk for exactly one AE storage channel. */
public final class MEInfiniteDisk extends AEBaseItem implements IStorageCell {

    public enum Kind {

        ITEMS("me_infinite_item_disk", "meInfiniteItemDisk", AEItemStackType.ITEM_STACK_TYPE),
        FLUIDS("me_infinite_fluid_disk", "meInfiniteFluidDisk", AEFluidStackType.FLUID_STACK_TYPE);

        final String texture;
        final String name;
        final IAEStackType<?> type;

        Kind(String texture, String name, IAEStackType<?> type) {
            this.texture = texture;
            this.name = name;
            this.type = type;
        }
    }

    private final Kind kind;
    private IIcon icon;

    public MEInfiniteDisk(Kind kind) {
        this.kind = kind;
        setUnlocalizedName("messtech." + kind.name);
        setTextureName("messtech:" + kind.texture);
        setMaxStackSize(1);
        setCreativeTab(CreativeTabs.tabMisc);
        setFeature(java.util.EnumSet.of(AEFeature.StorageCells));
    }

    public Kind getKind() {
        return kind;
    }

    @Override
    public IAEStackType<?> getStackType() {
        return kind.type;
    }

    @Override
    public boolean isEditable(ItemStack stack) {
        return true;
    }

    @Override
    public int getTotalTypes(ItemStack stack) {
        return Integer.MAX_VALUE;
    }

    public IMEInventoryHandler getCellInventory(ItemStack stack) {
        return createCellInventory(stack, null);
    }

    public IMEInventoryHandler<?> createCellInventory(ItemStack stack, ISaveProvider host) {
        MEInfiniteDiskInventory<?> inventory = new MEInfiniteDiskInventory<>(stack, kind, host);
        return kind == Kind.ITEMS
            ? new appeng.me.storage.ItemCellInventoryHandler((appeng.api.storage.IMEInventory) inventory)
            : new appeng.me.storage.FluidCellInventoryHandler((appeng.api.storage.IMEInventory) inventory);
    }

    @Override
    public int getBytes(ItemStack stack) {
        return 0;
    }

    @Override
    public int BytePerType(ItemStack stack) {
        return 0;
    }

    @Override
    public int getBytesPerType(ItemStack stack) {
        return 0;
    }

    @Override
    public boolean storableInStorageCell() {
        return false;
    }

    @Override
    public boolean isStorageCell(ItemStack stack) {
        return true;
    }

    @Override
    public double getIdleDrain() {
        return 0;
    }

    @Override
    public IAEStackInventory getConfigAEInventory(ItemStack stack) {
        return new CellConfig(stack);
    }

    @Override
    public IInventory getUpgradesInventory(ItemStack stack) {
        return new CellUpgrades(stack, 0);
    }

    @Override
    public FuzzyMode getFuzzyMode(ItemStack stack) {
        return FuzzyMode.IGNORE_ALL;
    }

    @Override
    public void setFuzzyMode(ItemStack stack, FuzzyMode mode) {}

    @Override
    public String getUnlocalizedName(ItemStack stack) {
        return "item.messtech." + kind.name;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(net.minecraft.client.renderer.texture.IIconRegister register) {
        icon = register.registerIcon("messtech:" + kind.texture);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getIconFromDamage(int damage) {
        return icon == null ? itemIcon : icon;
    }

    @Override
    protected void getCheckedSubItems(Item item, CreativeTabs tab, List<ItemStack> items) {
        items.add(new ItemStack(this));
    }

    @Override
    public void onUpdate(ItemStack stack, World world, Entity entity, int slot, boolean held) {
        if (!world.isRemote) MTDiskSavedData.ensureUuid(stack);
    }

    @Override
    protected void addCheckedInformation(ItemStack stack, EntityPlayer player, List<String> lines,
        boolean displayMoreInfo) {
        IMEInventoryHandler<?> handler = AEApi.instance()
            .registries()
            .cell()
            .getCellInventory(stack, null, getStackType());
        if (handler instanceof ICellInventoryHandler<?>cellHandler
            && cellHandler.getCellInv() instanceof MEInfiniteDiskInventory<?>inventory) {
            String uuid = inventory.getUUID();
            if (!uuid.isEmpty()) lines.add(uuid);
        }
    }
}
