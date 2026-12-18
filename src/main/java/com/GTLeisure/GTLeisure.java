package com.GTLeisure;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.GTLeisure.common.migration.LegacyWirelessMigration;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLLoadCompleteEvent;
import cpw.mods.fml.common.event.FMLMissingMappingsEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;

/**
 * Independent mod entry for the GregTech Leisure content moved out of MessTech.
 *
 * <p>
 * The wireless ME network was originally registered under the {@code MessTech} mod id. It now owns its own mod id,
 * lifecycle entry, configuration, network channel, assets and mixin config. {@link LegacyWirelessMigration} keeps
 * existing worlds usable: old block/item ids are remapped through Forge's missing-mapping event, the old tile-entity id
 * is registered as an alias, and the old saved-data/config files are copied into the new names.
 */
@Mod(
    modid = GTLeisure.MODID,
    name = "GTLeisure",
    version = GTLeisure.VERSION,
    acceptedMinecraftVersions = "[1.7.10]",
    dependencies = "required-after:appliedenergistics2;required-after:gregtech;required-after:Baubles|Expanded;after:ServerUtilities",
    guiFactory = "com.GTLeisure.client.gui.config.GTLeisureGuiFactory")
public class GTLeisure {

    public static final String MODID = "gtleisure";
    public static final String VERSION = "1.0.0-mc1.7.10";
    public static final Logger LOG = LogManager.getLogger(MODID);

    @SidedProxy(clientSide = "com.GTLeisure.ClientProxy", serverSide = "com.GTLeisure.CommonProxy")
    public static CommonProxy proxy;

    public GTLeisure() {}

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        proxy.preInit(event);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init(event);
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        proxy.postInit(event);
    }

    @Mod.EventHandler
    public void completeInit(FMLLoadCompleteEvent event) {
        proxy.completeInit(event);
    }

    @Mod.EventHandler
    public void serverStopped(FMLServerStoppedEvent event) {
        proxy.serverStopped(event);
    }

    @Mod.EventHandler
    public void missingMappings(FMLMissingMappingsEvent event) {
        LegacyWirelessMigration.handleMissingMappings(event);
    }
}
