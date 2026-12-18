package com.appliedbotania;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import net.minecraft.network.INetHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.Configuration;

import com.appliedbotania.ae2.ManaCellHandler;
import com.appliedbotania.ae2.ManaStorageChannel;
import com.appliedbotania.ae2.WirelessManaRequests;
import com.appliedbotania.ae2.WirelessManaUpdate;
import com.appliedbotania.channel.ChannelSparkNetwork;
import com.appliedbotania.channel.EntityChannelSpark;
import com.appliedbotania.channel.ItemChannelSpark;
import com.appliedbotania.integration.WailaIntegration;
import com.appliedbotania.item.ItemManaCard;
import com.appliedbotania.item.ItemManaStorageCell;
import com.appliedbotania.pool.BlockFluixManaPool;
import com.appliedbotania.pool.InterfacePools;
import com.appliedbotania.pool.TileFluixManaPool;

import appeng.api.AEApi;
import appeng.api.storage.data.AEStackTypeRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.registry.EntityRegistry;
import cpw.mods.fml.common.registry.GameRegistry;

@Mod(
    modid = BotaniaApplie.ID,
    name = "Applied Botania",
    version = "1.3.2-mc1.7.10",
    acceptedMinecraftVersions = "[1.7.10]",
    dependencies = "required-after:appliedenergistics2;required-after:Botania;after:gregtech;after:dreamcraft")
public class BotaniaApplie {

    public static final String ID = "appliedbotania";
    private static final String[] TIERS = { "1k", "4k", "16k", "64k", "256k", "1m", "4m", "16m", "64m", "256m", "1g" };
    static final Item[] cells = new Item[TIERS.length];
    static final Item[] components = new Item[TIERS.length];
    static Item housing, basic, advanced;
    public static Item packet, poolCard, spark, mainSpark;
    public static BlockFluixManaPool pool;
    public static int radius;

    @SidedProxy(
        clientSide = "com.appliedbotania.client.ClientProxy",
        serverSide = "com.appliedbotania.BotaniaApplie$Proxy")
    public static Proxy proxy;

    public static class Proxy {

        public void init() {}

        public void syncMana(WirelessManaUpdate update, INetHandler connection) {}
    }

    public static final CreativeTabs TAB = new CreativeTabs(ID) {

        public Item getTabIconItem() {
            return cells[2];
        }
    };

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        Configuration config = new Configuration(event.getSuggestedConfigurationFile());
        config.load();
        boolean withHousing = config
            .getBoolean("enableManaCellHousing", "items", false, "Register a separate housing.");
        boolean withComponents = config
            .getBoolean("enableManaStorageComponent", "items", true, "Register components and cell recipes.");
        radius = config.getInt("transfer_radius", "channel_spark", 36, 1, 512, "Maximum spark link length in blocks.");
        if (config.hasChanged()) config.save();

        if (withHousing) housing = item(new Item(), "mana_cell_housing");
        for (int i = 0; i < TIERS.length; i++) {
            cells[i] = item(
                new ItemManaStorageCell(1L << (10 + 2 * i), i == 10 ? 6 : (i + 1) * .5),
                "mana_storage_cell_" + TIERS[i]);
            if (withComponents) components[i] = item(new Item(), "mana_storage_component_" + TIERS[i]);
        }
        packet = item(new Item().setMaxStackSize(1), "mana_packet").setCreativeTab(null);
        basic = item(new ItemManaCard(40), "mana_card_basic");
        advanced = item(new ItemManaCard(200), "mana_card_advanced");
        poolCard = item(new ItemManaCard(0), "fluixpool_card");
        spark = item(new ItemChannelSpark(false), "channel_spark");
        mainSpark = item(new ItemChannelSpark(true), "main_channel_spark");
        EntityRegistry.registerModEntity(EntityChannelSpark.class, "channel_spark", 1, this, 64, 10, false);
        pool = new BlockFluixManaPool();
        GameRegistry.registerBlock(pool, "fluix_mana_pool");
        GameRegistry.registerTileEntity(TileFluixManaPool.class, ID + ":fluix_mana_pool");
        AEStackTypeRegistry.register(ManaStorageChannel.INSTANCE);
    }

    private static Item item(Item item, String key) {
        item.setUnlocalizedName(ID + "." + key)
            .setTextureName(ID + ":" + key)
            .setCreativeTab(TAB);
        GameRegistry.registerItem(item, key);
        return item;
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        WirelessManaRequests.register();
        ManaCellHandler handler = new ManaCellHandler();
        AEApi.instance()
            .registries()
            .cell()
            .addCellHandler(handler);
        FMLCommonHandler.instance()
            .bus()
            .register(handler);
        ChannelSparkNetwork network = new ChannelSparkNetwork();
        FMLCommonHandler.instance()
            .bus()
            .register(network);
        MinecraftForge.EVENT_BUS.register(network);
        InterfacePools pools = new InterfacePools();
        MinecraftForge.EVENT_BUS.register(pools);
        FMLCommonHandler.instance()
            .bus()
            .register(pools);
        Recipes.register();
        WailaIntegration.register();
        proxy.init();
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        if (components[0] != null && Loader.isModLoaded("gregtech") && Loader.isModLoaded("dreamcraft")) {
            ManaComponentRecipes.register();
        }
    }
}
