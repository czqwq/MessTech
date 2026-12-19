package com.MessTech.common.machine.steam;

import static gregtech.api.enums.TierEU.RECIPE_LV;
import static gregtech.api.recipe.RecipeMaps.assemblerRecipes;
import static gregtech.api.util.GTRecipeBuilder.SECONDS;

import java.util.List;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import baubles.api.BaubleType;
import baubles.api.BaublesApi;
import baubles.api.IBauble;
import cpw.mods.fml.common.registry.GameRegistry;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.util.GTOreDictUnificator;

/** The current wearer determines the steam network. No player or machine is bound to the item. */
public final class MTSteamGoggles extends Item implements IBauble {

    private static final MTSteamGoggles INSTANCE = new MTSteamGoggles();

    private MTSteamGoggles() {
        setUnlocalizedName("messtech.steamEnergyGoggles");
        setTextureName("messtech:steamEnergyGoggles");
        setCreativeTab(GregTechAPI.TAB_GREGTECH);
        setMaxStackSize(1);
    }

    public static void register() {
        GameRegistry.registerItem(INSTANCE, "SteamEnergyGoggles");
    }

    public static void addRecipe() {
        GTValues.RA.stdBuilder()
            .itemInputs(
                new ItemStack(Blocks.glass_pane, 2),
                GTOreDictUnificator.get(OrePrefixes.plate, Materials.Bronze, 2),
                GTOreDictUnificator.get(OrePrefixes.plate, Materials.Copper, 2),
                new ItemStack(Items.leather),
                new ItemStack(Items.gold_ingot),
                new ItemStack(Blocks.redstone_block))
            .itemOutputs(new ItemStack(INSTANCE))
            .duration(30 * SECONDS)
            .eut(RECIPE_LV)
            .addTo(assemblerRecipes);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltip, boolean advanced) {
        tooltip.add(StatCollector.translateToLocal("messtech.steam.goggles.equip"));
        tooltip.add(StatCollector.translateToLocal("messtech.steam.goggles.description"));
    }

    public static boolean isWorn(EntityPlayer player) {
        if (player == null) return false;
        IInventory inventory = BaublesApi.getBaubles(player);
        if (inventory == null) return false;
        for (int slot = 0; slot < inventory.getSizeInventory(); slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (stack != null && stack.stackSize > 0 && stack.getItem() == INSTANCE) return true;
        }
        return false;
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (world.isRemote || stack.stackSize <= 0 || !canEquip(stack, player)) return stack;
        IInventory inventory = BaublesApi.getBaubles(player);
        if (inventory == null) return stack;
        for (int slot = 0; slot < inventory.getSizeInventory(); slot++) {
            if (inventory.getStackInSlot(slot) != null || !inventory.isItemValidForSlot(slot, stack)) continue;
            ItemStack equipped = stack.copy();
            equipped.stackSize = 1;
            inventory.setInventorySlotContents(slot, equipped);
            inventory.markDirty();
            if (!player.capabilities.isCreativeMode) --stack.stackSize;
            break;
        }
        return stack;
    }

    @Override
    public BaubleType getBaubleType(ItemStack stack) {
        return BaubleType.UNIVERSAL;
    }

    @Override
    public boolean canEquip(ItemStack stack, EntityLivingBase entity) {
        return entity instanceof EntityPlayer player && !isWorn(player);
    }

    @Override
    public boolean canUnequip(ItemStack stack, EntityLivingBase entity) {
        return true;
    }

    @Override
    public void onEquipped(ItemStack stack, EntityLivingBase entity) {}

    @Override
    public void onUnequipped(ItemStack stack, EntityLivingBase entity) {}

    @Override
    public void onWornTick(ItemStack stack, EntityLivingBase entity) {}
}
