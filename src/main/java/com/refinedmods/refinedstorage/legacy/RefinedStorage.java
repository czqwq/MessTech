package com.refinedmods.refinedstorage.legacy;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.event.world.WorldEvent;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.refinedmods.refinedstorage.legacy.craft.RSCrafting;
import com.refinedmods.refinedstorage.legacy.grid.RSGridConfig;
import com.refinedmods.refinedstorage.legacy.integration.ae2.Exposer;
import com.refinedmods.refinedstorage.legacy.integration.waila.RSWaila;
import com.refinedmods.refinedstorage.legacy.matrix.GridMatrix;
import com.refinedmods.refinedstorage.legacy.menu.RSMenu;
import com.refinedmods.refinedstorage.legacy.network.RSNetworks;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;
import com.refinedmods.refinedstorage.legacy.recipe.RSRecipes;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.storage.RSStorage;
import com.refinedmods.refinedstorage.legacy.wireless.RSWireless;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Forge entry point for the embedded Refined Storage 2 port. All registries belong to this mod container. */
@Mod(
    modid = RefinedStorage.MODID,
    name = "Refined Storage",
    version = RefinedStorage.VERSION,
    acceptedMinecraftVersions = "[1.7.10]",
    dependencies = "required-after:dreamcraft;required-after:gregtech;after:appliedenergistics2;after:IC2;after:Waila;after:NotEnoughItems")
public final class RefinedStorage {

    public static final String MODID = "refinedstorage";
    public static final String VERSION = "3.2.1-dev-mc1.7.10-r3";
    public static final Logger LOG = LogManager.getLogger(MODID);

    @Mod.Instance(MODID)
    public static RefinedStorage INSTANCE;

    @SidedProxy(
        clientSide = "com.refinedmods.refinedstorage.legacy.RSClientProxy",
        serverSide = "com.refinedmods.refinedstorage.legacy.RefinedStorage$Proxy")
    public static Proxy proxy;

    public static final CreativeTabs TAB = new CreativeTabs(MODID) {

        @Override
        @SideOnly(Side.CLIENT)
        public Item getTabIconItem() {
            return RSContent.item("controller");
        }
    };

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        Configuration config = new Configuration(event.getSuggestedConfigurationFile());
        config.load();
        RSEnergy.configure(config);
        RSWireless.configure(config);
        GridMatrix.configure(config);
        RSGridConfig.configure(config);
        if (config.hasChanged()) config.save();
        RSContent.register();
        RSMenu.register();
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        FMLCommonHandler.instance()
            .bus()
            .register(this);
        MinecraftForge.EVENT_BUS.register(this);
        RSAccess.register();
        if (Loader.isModLoaded("appliedenergistics2")) Exposer.register();
        RSWaila.register();
        proxy.init();
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        RSRecipes.register();
    }

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) RSNetworks.tick();
    }

    @SubscribeEvent
    public void unload(WorldEvent.Unload event) {
        if (!event.world.isRemote) RSNetworks.unload(event.world);
    }

    @Mod.EventHandler
    public void stopped(FMLServerStoppedEvent event) {
        RSMenu.shutdown();
        RSCrafting.clear();
        RSNetworks.clear();
        RSAccess.clear();
        RSStorage.clear();
    }

    public static class Proxy {

        public void init() {}
    }
}
