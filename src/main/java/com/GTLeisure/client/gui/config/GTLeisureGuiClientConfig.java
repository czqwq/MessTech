package com.GTLeisure.client.gui.config;

import net.minecraft.client.gui.GuiScreen;

import com.GTLeisure.Config;
import com.GTLeisure.GTLeisure;
import com.gtnewhorizon.gtnhlib.config.ConfigException;
import com.gtnewhorizon.gtnhlib.config.SimpleGuiConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class GTLeisureGuiClientConfig extends SimpleGuiConfig {

    public GTLeisureGuiClientConfig(GuiScreen parentScreen) throws ConfigException {
        super(parentScreen, GTLeisure.MODID, "GTLeisure", false, Config.class);
    }
}
