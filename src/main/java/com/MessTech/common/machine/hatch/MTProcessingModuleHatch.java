package com.MessTech.common.machine.hatch;

import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import com.MessTech.common.items.MTItemProcessingModule;
import com.MessTech.common.machine.AIC.assembly.AssemblyMachineCatalog;

import gregtech.api.enums.Textures;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.render.TextureFactory;

/** The renamed credential hatch stores paid processing modules, separate from AE-delivered ingredients. */
public final class MTProcessingModuleHatch extends MTEHatchInputBus {

    private static IIconContainer overlay;

    @Override
    @cpw.mods.fml.relauncher.SideOnly(cpw.mods.fml.relauncher.Side.CLIENT)
    public void registerIcons(net.minecraft.client.renderer.texture.IIconRegister register) {
        overlay = Textures.BlockIcons.custom("messtech", "AIC/processing_hatch");
        super.registerIcons(register);
    }

    public MTProcessingModuleHatch(int id, String name, String regional) {
        super(
            id,
            name,
            regional,
            5,
            36,
            new String[] { StatCollector.translateToLocal("aic.assembly.modulehatch.help") });
        disableSort = true;
        disableFilter = true;
    }

    private MTProcessingModuleHatch(String name, String[] description, ITexture[][][] textures) {
        super(name, 5, 36, description, textures);
        disableSort = true;
        disableFilter = true;
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTProcessingModuleHatch(mName, mDescriptionArray, mTextures);
    }

    @Override
    public int getCircuitSlot() {
        return -1;
    }

    @Override
    public boolean allowSelectCircuit() {
        return false;
    }

    @Override
    public String[] getDescription() {
        return new String[] { StatCollector.translateToLocal("aic.assembly.modulehatch.help") };
    }

    @Override
    public void loadNBTData(net.minecraft.nbt.NBTTagCompound tag) {
        super.loadNBTData(tag);
        disableSort = true;
        disableFilter = true;
    }

    @Override
    public int getInventoryStackLimit() {
        return 1;
    }

    @Override
    public boolean isItemValidForSlot(int slot, ItemStack stack) {
        return MTItemProcessingModule.isPacked(stack) && AssemblyMachineCatalog.resolve(stack) != null;
    }

    @Override
    public boolean allowPutStack(IGregTechTileEntity base, int slot, ForgeDirection side, ItemStack stack) {
        return isItemValidForSlot(slot, stack);
    }

    @Override
    public void onScrewdriverRightClick(ForgeDirection side, net.minecraft.entity.player.EntityPlayer player, float x,
        float y, float z, ItemStack tool) {}

    @Override
    public ITexture[] getTexturesActive(ITexture base) {
        return new ITexture[] { base, TextureFactory.of(overlay) };
    }

    @Override
    public ITexture[] getTexturesInactive(ITexture base) {
        return getTexturesActive(base);
    }
}
