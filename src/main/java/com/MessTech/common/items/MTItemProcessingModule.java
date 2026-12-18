package com.MessTech.common.items;

import java.util.List;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.IIcon;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.MessTech.common.machine.AIC.assembly.AssemblyMachineCatalog;
import com.MessTech.common.machine.AIC.assembly.AssemblyMachineCatalog.Configuration;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.GregTechAPI;

public final class MTItemProcessingModule extends Item {

    // Both legacy forms used metadata 0. Keep it for valuable packed modules, including those still in storage.
    // The research station and assembly line compare raw metadata and ignore the entire assembly tag.
    private static final int BLANK = 1;

    private final boolean debugVariant;
    private final String iconBase;
    private IIcon blank;
    private IIcon packed;

    public MTItemProcessingModule() {
        this("messtech.processingModule", "processing_module", false);
    }

    public MTItemProcessingModule(String unlocalizedName, String iconBase, boolean debugVariant) {
        this.debugVariant = debugVariant;
        this.iconBase = iconBase;
        setUnlocalizedName(unlocalizedName);
        setCreativeTab(GregTechAPI.TAB_GREGTECH);
        setHasSubtypes(true);
        setMaxStackSize(1);
    }

    public ItemStack blankStack() {
        return new ItemStack(this, 1, debugVariant ? 0 : BLANK);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void getSubItems(Item item, CreativeTabs tab, List<ItemStack> items) {
        items.add(blankStack());
    }

    @Override
    public void onUpdate(ItemStack stack, World world, Entity owner, int slot, boolean held) {
        if (!world.isRemote && !debugVariant
            && stack.getItemDamage() == 0
            && (!stack.hasTagCompound() || !stack.getTagCompound()
                .hasKey("assembly"))) {
            stack.setItemDamage(BLANK);
        }
    }

    public boolean isDebugVariant() {
        return debugVariant;
    }

    public static boolean isDebug(ItemStack stack) {
        return isPacked(stack) && ((MTItemProcessingModule) stack.getItem()).debugVariant
            && stack.getTagCompound()
                .getCompoundTag("assembly")
                .getBoolean("debug");
    }

    public static boolean isPacked(ItemStack stack) {
        return stack != null && stack.stackSize == 1
            && stack.getItem() instanceof MTItemProcessingModule
            && stack.hasTagCompound()
            && !stack.getTagCompound()
                .getCompoundTag("assembly")
                .getBoolean("display")
            && stack.getTagCompound()
                .getCompoundTag("assembly")
                .getLong("quantity") > 0;
    }

    public static long quantity(ItemStack stack) {
        return isPacked(stack) ? stack.getTagCompound()
            .getCompoundTag("assembly")
            .getLong("quantity") : 0;
    }

    public static ItemStack create(Configuration configuration, long quantity) {
        return create(configuration, quantity, false);
    }

    public static ItemStack create(Configuration configuration, long quantity, boolean debug) {
        ItemStack stack = new ItemStack(debug ? MTItems.debugProcessingModule : MTItems.processingModule);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("version", 3);
        if (!configuration.selection()
            .isEmpty()) tag.setIntArray("choices", configuration.choices());
        tag.setTag(
            "controller",
            configuration.controller()
                .writeToNBT(new NBTTagCompound()));
        tag.setTag(
            "materials",
            configuration.materials()
                .write());
        tag.setInteger("profile", configuration.profile());
        tag.setLong("quantity", quantity);
        tag.setBoolean("debug", debug);
        stack.setTagCompound(new NBTTagCompound());
        stack.getTagCompound()
            .setTag("assembly", tag);
        return stack;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister register) {
        blank = register.registerIcon("messtech:" + iconBase + "_blank");
        packed = register.registerIcon("messtech:" + iconBase + "_packed");
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getIconIndex(ItemStack stack) {
        return isPacked(stack) || stack.hasTagCompound() && stack.getTagCompound()
            .getCompoundTag("assembly")
            .getBoolean("display") ? packed : blank;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getIconFromDamage(int damage) {
        return blank;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltip, boolean advanced) {
        tooltip.add(StatCollector.translateToLocal("aic.assembly.module.help"));
        if (debugVariant) tooltip.add(StatCollector.translateToLocal("aic.assembly.debugModule.help"));
        if (stack.hasTagCompound() && stack.getTagCompound()
            .getCompoundTag("assembly")
            .getBoolean("display")) {
            tooltip.add(StatCollector.translateToLocal("aic.assembly.module.display"));
        }
        if (isPacked(stack)) {
            NBTTagCompound tag = stack.getTagCompound()
                .getCompoundTag("assembly");
            ItemStack controller = ItemStack.loadItemStackFromNBT(tag.getCompoundTag("controller"));
            if (controller != null) tooltip.add(controller.getDisplayName());
            tooltip.add(StatCollector.translateToLocalFormatted("aic.assembly.module.quantity", quantity(stack)));
            Configuration configuration = AssemblyMachineCatalog.resolve(stack);
            if (configuration == null) tooltip.add(StatCollector.translateToLocal("aic.assembly.module.repack"));
            else if (!debugVariant) {
                tooltip.add(
                    StatCollector.translateToLocalFormatted("aic.assembly.module.profile", configuration.profile()));
                if (configuration.godforgeSlots() > 0) tooltip.add(
                    StatCollector.translateToLocalFormatted(
                        "aic.assembly.module.godforge",
                        configuration.godforgeSlots() / 4 - 1,
                        configuration.godforgeSlots()));
                for (ItemStack choice : configuration.selectedItems())
                    tooltip.add("\u00a77  " + choice.getDisplayName());
            }
        }
    }
}
