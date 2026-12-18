package com.MessTech.common.items;

import java.util.List;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.oredict.OreDictionary;
import net.minecraftforge.oredict.ShapelessOreRecipe;

import baubles.api.BaubleType;
import baubles.api.BaublesApi;
import baubles.api.IBauble;
import cpw.mods.fml.common.registry.GameRegistry;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.GregTechAPI;

public final class MTItemAngelWings extends Item implements IBauble {

    public static final int NONE = 0;
    public static final int EMA = 1;
    static final int UNEQUIPPED = -1;

    @SideOnly(Side.CLIENT)
    private IIcon emaIcon;

    public MTItemAngelWings() {
        setUnlocalizedName("messtech.angelWings");
        setTextureName("messtech:angelWings");
        setCreativeTab(GregTechAPI.TAB_GREGTECH);
        setMaxStackSize(1);
        setHasSubtypes(true);
    }

    public void registerRecipes() {
        Item tiara = GameRegistry.findItem("Botania", "flightTiara");
        if (tiara != null) {
            GameRegistry.addRecipe(
                new ShapelessOreRecipe(
                    new ItemStack(this, 1, NONE),
                    new ItemStack(tiara, 1, OreDictionary.WILDCARD_VALUE),
                    Items.nether_star));
        }
        GameRegistry.addShapelessRecipe(new ItemStack(this, 1, EMA), new ItemStack(this, 1, NONE));
        GameRegistry.addShapelessRecipe(new ItemStack(this, 1, NONE), new ItemStack(this, 1, EMA));
    }

    private static int style(int metadata) {
        return metadata == EMA ? EMA : NONE;
    }

    public boolean hasEmaWings(EntityPlayer player) {
        return getEquippedStyle(player) == EMA;
    }

    int getEquippedStyle(EntityPlayer player) {
        IInventory inventory = BaublesApi.getBaubles(player);
        if (inventory == null) return UNEQUIPPED;

        int style = UNEQUIPPED;
        for (int slot = 0; slot < inventory.getSizeInventory(); slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (stack == null || stack.stackSize <= 0 || stack.getItem() != this) continue;
            if (style(stack.getItemDamage()) == EMA) return EMA;
            style = NONE;
        }
        return style;
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (world.isRemote) return stack;
        IInventory inventory = BaublesApi.getBaubles(player);
        if (inventory == null) return stack;

        for (int slot = 0; slot < inventory.getSizeInventory(); slot++) {
            if (inventory.getStackInSlot(slot) != null || !inventory.isItemValidForSlot(slot, stack)) continue;
            ItemStack equipped = stack.copy();
            equipped.stackSize = 1;
            inventory.setInventorySlotContents(slot, equipped);
            inventory.markDirty();
            // 1.7.10's ItemInWorldManager reads stackSize and clears an empty hand itself.
            if (!player.capabilities.isCreativeMode) --stack.stackSize;
            break;
        }
        return stack;
    }

    @Override
    public BaubleType getBaubleType(ItemStack stack) {
        return BaubleType.AMULET;
    }

    @Override
    public boolean canEquip(ItemStack stack, EntityLivingBase entity) {
        return entity instanceof EntityPlayer;
    }

    @Override
    public boolean canUnequip(ItemStack stack, EntityLivingBase entity) {
        return true;
    }

    @Override
    public void onWornTick(ItemStack stack, EntityLivingBase entity) {}

    @Override
    public void onEquipped(ItemStack stack, EntityLivingBase entity) {}

    @Override
    public void onUnequipped(ItemStack stack, EntityLivingBase entity) {}

    @Override
    public String getUnlocalizedName(ItemStack stack) {
        return getUnlocalizedName() + (style(stack.getItemDamage()) == EMA ? ".ema" : ".none");
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void getSubItems(Item item, CreativeTabs tab, List<ItemStack> stacks) {
        stacks.add(new ItemStack(item, 1, NONE));
        stacks.add(new ItemStack(item, 1, EMA));
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister register) {
        super.registerIcons(register);
        emaIcon = register.registerIcon("messtech:angelWingsEma");
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getIconFromDamage(int metadata) {
        return style(metadata) == EMA ? emaIcon : itemIcon;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltip, boolean advanced) {
        tooltip.add(StatCollector.translateToLocal("messtech.angelWings.flight"));
        if (style(stack.getItemDamage()) == EMA) {
            tooltip.add(StatCollector.translateToLocal("messtech.angelWings.ema"));
        }
    }
}
