package com.GTLeisure;

import com.GTLeisure.common.migration.LegacyWirelessMigration;
import com.GTLeisure.common.network.GTLeisureNetwork;
import com.GTLeisure.common.recipe.WirelessRecipes;
import com.GTLeisure.common.wireless.WirelessContent;
import com.GTLeisure.common.wireless.WirelessNetworkRuntime;
import com.gtnewhorizon.gtnhlib.config.ConfigException;
import com.gtnewhorizon.gtnhlib.config.ConfigurationManager;

import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLLoadCompleteEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;

public class CommonProxy {

    public void preInit(FMLPreInitializationEvent event) {
        LegacyWirelessMigration.migrateConfig(event);
        try {
            ConfigurationManager.registerConfig(Config.class);
        } catch (ConfigException e) {
            throw new RuntimeException("Failed to register the GTLeisure configuration", e);
        }

        GTLeisureNetwork.register();
        // Tool item, Baubles slot, picker factory, interaction listeners and the server-side link maintenance.
        WirelessContent.preInit();
    }

    public void init(FMLInitializationEvent event) {}

    public void postInit(FMLPostInitializationEvent event) {
        // Blocks and tile entities register during postInit, the same point MessTech used before the migration.
        WirelessContent.registerBlocks();
    }

    public void completeInit(FMLLoadCompleteEvent event) {
        // Register after every mod has filled the GT recipe maps, matching the old MessTech load timing.
        WirelessRecipes.load();
    }

    public void serverStopped(FMLServerStoppedEvent event) {
        WirelessNetworkRuntime.onServerStopped();
    }
}
