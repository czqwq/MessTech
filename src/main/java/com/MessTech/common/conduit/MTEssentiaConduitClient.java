package com.MessTech.common.conduit;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.util.IIcon;
import net.minecraftforge.client.MinecraftForgeClient;

import com.enderio.core.client.render.IconUtil;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import crazypants.enderio.conduit.ConduitDisplayMode;
import crazypants.enderio.conduit.item.ItemConduit;
import crazypants.enderio.conduit.render.ItemConduitRenderer;
import crazypants.enderio.gui.IconEIO;

@SideOnly(Side.CLIENT)
public final class MTEssentiaConduitClient {

    public static IIcon pipe;
    public static IIcon core;
    public static IIcon input;
    public static IIcon output;
    public static IIcon inOutInput;
    public static IIcon inOutOutput;
    public static IIcon connector;

    private MTEssentiaConduitClient() {}

    public static void init() {
        if (!MTEssentiaConduits.enabled()) return;
        MinecraftForgeClient.registerItemRenderer(MTEssentiaConduits.item, new ItemConduitRenderer());
        IconUtil.addIconProvider(new IconUtil.IIconProvider() {

            @Override
            public void registerIcons(IIconRegister register) {
                pipe = register.registerIcon("messtech:ender_essentia_conduit");
                core = register.registerIcon("messtech:ender_essentia_conduit_core");
                input = register.registerIcon(ItemConduit.ICON_KEY_INPUT);
                output = register.registerIcon(ItemConduit.ICON_KEY_OUTPUT);
                inOutInput = register.registerIcon(ItemConduit.ICON_KEY_IN_OUT_IN);
                inOutOutput = register.registerIcon(ItemConduit.ICON_KEY_IN_OUT_OUT);
                connector = register.registerIcon(ItemConduit.ICON_KEY_IN_OUT_BG);
            }

            @Override
            public int getTextureType() {
                return 0;
            }
        });
        ConduitDisplayMode mode = new ConduitDisplayMode(
            MTEnderEssentiaConduit.class,
            IconEIO.WRENCH_OVERLAY_FLUID,
            IconEIO.WRENCH_OVERLAY_FLUID_OFF);
        mode.setName("essentia");
        ConduitDisplayMode.registerDisplayMode(mode);
    }
}
