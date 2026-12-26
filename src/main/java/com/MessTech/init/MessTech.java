package com.MessTech.init;

import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.MessTech.common.ae2.MTBetterP2PCompat;
import com.MessTech.common.items.MTItemOreDictGroups;
import com.MessTech.common.potion.MTSustenanceEffects;
import com.MessTech.common.recipe.ExtraRecipes;
import com.MessTech.common.recipe.GTRecipes;
import com.MessTech.common.recipe.MTBloodMagicRecipes;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLLoadCompleteEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.common.network.NetworkCheckHandler;
import cpw.mods.fml.relauncher.Side;
import gregtech.api.enums.Mods;
import io.github.extendedheight.ExtendedHeightMod;

@Mod(
    modid = MessTech.MODID,
    version = com.MessTech.init.Tags.VERSION,
    name = "MessTech",
    guiFactory = "com.MessTech.client.gui.config.MTGuiFactory",
    acceptedMinecraftVersions = "[1.7.10]",
    dependencies = "required-after:gregtech; required-after:tectech; required-after:structurelib; required-after:AppleCore; required-after:Thaumcraft; required-after:Baubles|Expanded; after:EnderIO")
public class MessTech {

    public static final String MODID = "MessTech";
    public static final Logger LOG = LogManager.getLogger(MODID);
    public static final Logger MT_LOG = LogManager.getLogger(MODID);

    @SidedProxy(clientSide = "com.MessTech.init.ClientProxy", serverSide = "com.MessTech.init.CommonProxy")
    public static CommonProxy proxy;

    /** The mod object itself; {@code EntityRegistry#registerModEntity} wants it. Set by FML's constructor call. */
    public static MessTech instance;

    @NetworkCheckHandler
    public boolean matchingHeightProtocol(Map<String, String> remote, Side side) {
        if (!remote.containsKey(MODID)) return false;
        return Loader.isModLoaded(ExtendedHeightMod.MODID)
            ? ExtendedHeightMod.VERSION.equals(remote.get(ExtendedHeightMod.MODID))
            : !remote.containsKey(ExtendedHeightMod.MODID);
    }

    public MessTech() {
        instance = this;
        // The materials must be handed to GT here: Materials.init() runs in GT's own preInit, before this mod's, and
        // IMaterialHandler#onMaterialsInit is only ever called from inside it.
        com.MessTech.common.material.MTChaosMatter.register();
        com.MessTech.common.material.MTRainbow.register();
    }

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
    public void serverStarting(FMLServerStartingEvent event) {
        proxy.serverStarting(event);
    }

    @Mod.EventHandler
    public void completeInit(FMLLoadCompleteEvent event) {
        MTSustenanceEffects.verifyRegistration();
        MTBetterP2PCompat.register();
        // Every mod's items exist by now: one pack-wide scan registers the armor/sword/unstackable ore dictionary
        // filter groups (see MTItemOreDictGroups).
        if (Config.general.ITEM_OREDICT_GROUPS) {
            MTItemOreDictGroups.register();
        }
        GTRecipes.loadRecipes();
        if (Mods.BloodMagic.isModLoaded()) {
            MTBloodMagicRecipes.register();
        }
        // No NEI-only pools here: other mods are still adding their source recipes in this same event. The client
        // builds them on its first tick (MTClientRecipePools), the server at FMLServerStartedEvent.
        if (Mods.Computronics.isModLoaded() && Mods.Thaumcraft.isModLoaded() && Mods.Avaritia.isModLoaded()) {
            ExtraRecipes.loadReplacementRecipes();
        }
        if (Mods.Forestry.isModLoaded() && Mods.ExtraBees.isModLoaded() && Mods.MagicBees.isModLoaded()) {
            ExtraRecipes.loadBeeRecipes();
        }
    }

    @Mod.EventHandler
    public void serverStarted(FMLServerStartedEvent event) {
        proxy.serverStarted(event);
    }

    @Mod.EventHandler
    public void serverStopped(FMLServerStoppedEvent event) {
        proxy.serverStopped(event);
    }
}
