package com.MessTech.common.conduit;

import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import crazypants.enderio.ModObject;
import crazypants.enderio.conduit.AbstractItemConduit;
import crazypants.enderio.conduit.IConduit;
import crazypants.enderio.conduit.ItemConduitSubtype;

public class MTItemEnderEssentiaConduit extends AbstractItemConduit {

    public MTItemEnderEssentiaConduit() {
        // The parent requires a ModObject only for its defaults; registration and names are owned by MessTech.
        super(
            ModObject.itemLiquidConduit,
            new ItemConduitSubtype("enderEssentiaConduit", "messtech:ender_essentia_conduit"));
        setHasSubtypes(false);
        setUnlocalizedName("messtech.enderEssentiaConduit");
    }

    @Override
    public String getUnlocalizedName(ItemStack stack) {
        return getUnlocalizedName();
    }

    @Override
    public Class<? extends IConduit> getBaseConduitType() {
        return MTEnderEssentiaConduit.class;
    }

    @Override
    public IConduit createConduit(ItemStack stack, EntityPlayer player) {
        MTEnderEssentiaConduit conduit = new MTEnderEssentiaConduit();
        conduit.readStorage(stack.getTagCompound());
        return conduit;
    }

    @Override
    public boolean shouldHideFacades(ItemStack stack, EntityPlayer player) {
        return true;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> lines, boolean advanced) {
        lines.add(StatCollector.translateToLocal("messtech.essentiaConduit.rate"));
        lines.add(StatCollector.translateToLocal("messtech.essentiaConduit.ports"));
        lines.add(StatCollector.translateToLocal("messtech.essentiaConduit.controls"));
        lines.add(StatCollector.translateToLocal("messtech.essentiaConduit.provider"));
        if (stack.hasTagCompound() && stack.getTagCompound()
            .getTagList("essentia", 10)
            .tagCount() > 0) {
            lines.add(StatCollector.translateToLocal("messtech.essentiaConduit.buffered"));
        }
    }
}
