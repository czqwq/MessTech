package com.colossalchest2;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.oredict.OreDictionary;

import com.colossalchest2.api.upgrade.ChestUpgrade;
import com.colossalchest2.api.upgrade.ICapacityModifiers;
import com.colossalchest2.config.ChestTables;
import com.colossalchest2.config.TableSync;
import com.colossalchest2.storage.CompressionFamilies;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLLoadCompleteEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.common.registry.GameRegistry;
import cpw.mods.fml.relauncher.Side;

@Mod(
    modid = ColossalChests.ID,
    name = "Colossal Chests 2",
    version = "1.0.3-mc1.7.10",
    acceptedMinecraftVersions = "[1.7.10]",
    dependencies = "after:etfuturum;after:gregtech")
public class ColossalChests {

    public static final String ID = "colossalchests2";
    static final String WALL = "wallColossalChest2";
    @Mod.Instance(ID)
    public static ColossalChests instance;
    @SidedProxy(clientSide = "com.colossalchest2.client.ClientProxy", serverSide = "com.colossalchest2.CommonProxy")
    public static CommonProxy proxy;
    private static SimpleNetworkWrapper network;
    private boolean useGregTechRecipes;

    public static void sendTo(EntityPlayerMP player, IMessage message) {
        network.sendTo(message, player);
    }

    public static final CreativeTabs TAB = new CreativeTabs(ID) {

        public Item getTabIconItem() {
            return Item.getItemFromBlock(Tier.WOOD.core);
        }
    };
    public static int baseSlots, maxSlots, maxItems, radius, maxRadius;
    public static boolean acceptTools, magnetEnabled, displayItemFrameStyle;
    public static final int[] depth = new int[11];
    public static ChestItem tool;

    public static final class Tier {

        public static final Tier WOOD = builtin("wood"), COPPER = builtin("copper"), IRON = builtin("iron"),
            GOLD = builtin("gold"), DIAMOND = builtin("diamond"), OBSIDIAN = builtin("obsidian"),
            NETHERITE = builtin("netherite");
        public static final List<Tier> BUILT_IN = List.of(WOOD, COPPER, IRON, GOLD, DIAMOND, OBSIDIAN, NETHERITE);
        private static final List<Tier> all = new ArrayList<>(BUILT_IN);
        public final ResourceLocation id;
        public final int maxSize;
        public ChestBlock core, wall;

        private static Tier builtin(String key) {
            return new Tier(new ResourceLocation(ID, key));
        }

        Tier(ResourceLocation id) {
            this.id = id;
            ChestTables.load(id, true);
            maxSize = ChestTables.local()
                .getMaterial(id)
                .maxSize();
        }

        public String key() {
            return id.getResourcePath();
        }

        public int sockets() {
            return ChestTables.local()
                .getMaterial(id)
                .upgradeSlots();
        }

        public static Tier[] values() {
            return all.toArray(new Tier[0]);
        }

        public static List<Tier> ordered(ChestTables tables) {
            List<Tier> ordered = new ArrayList<>();
            List<Tier> pending = new ArrayList<>(all);
            pending.sort(java.util.Comparator.comparing(t -> t.id.toString()));
            for (Tier t : pending) {
                ResourceLocation parent = tables.getMaterial(t.id)
                    .after()
                    .orElse(null);
                if (parent == null || find(parent.toString()) == null) append(t, pending, ordered, tables);
            }
            // Cycles in addon ordering must not hide materials or recurse indefinitely.
            for (Tier t : pending) append(t, pending, ordered, tables);
            return ordered;
        }

        private static void append(Tier tier, List<Tier> all, List<Tier> result, ChestTables tables) {
            if (result.contains(tier)) return;
            result.add(tier);
            for (Tier next : all) if (tier.id.equals(
                tables.getMaterial(next.id)
                    .after()
                    .orElse(null)))
                append(next, all, result, tables);
        }

        public static Tier find(String name) {
            Tier match = null;
            for (Tier t : all) {
                if (t.id.toString()
                    .equals(name)) return t;
                if (t.key()
                    .equals(name)) {
                    if (match != null) return null;
                    match = t;
                }
            }
            return match;
        }
    }

    public enum Part {

        CORE,
        WALL,
        INTERFACE,
        VOID,
        DISPLAY,
        MAGNET,
        REDSTONE,
        MINI,
        ADDON;

        public ChestBlock block;

        public boolean io() {
            return this == INTERFACE || this == VOID;
        }

        public boolean functional() {
            return this != ADDON && this != CORE && this != WALL && this != MINI;
        }
    }

    public static final class Upgrade {

        public static final ChestUpgrade DEPTH = new ChestUpgrade(new ResourceLocation(ID, "depth")) {

            public void applyProfile(ICapacityModifiers modifiers, int count) {
                for (int i = 0; i < count; i++) modifiers.multiplyDepth(getProperties().value());
                modifiers.addNonStackableFactor(count);
            }
        };
        public static final ChestUpgrade SLOT_EXPANSION = new ChestUpgrade(new ResourceLocation(ID, "slot_expansion")) {

            public int getExtraSlots(int count) {
                long value = getProperties().value();
                if (count <= 0 || value <= 0) return 0;
                if (value > Integer.MAX_VALUE / (long) count) return Integer.MAX_VALUE;
                return (int) (count * value);
            }
        };
        public static final ChestUpgrade LOCK = new ChestUpgrade(new ResourceLocation(ID, "lock"));
        public static final ChestUpgrade BUNDLING = new ChestUpgrade(new ResourceLocation(ID, "bundling")) {

            public void applyProfile(ICapacityModifiers modifiers, int count) {
                for (int i = 0; i < count; i++) modifiers.multiplyNonStackable(getProperties().value());
            }
        };
        public static final ChestUpgrade VOID = new ChestUpgrade(new ResourceLocation(ID, "void"));
        public static final ChestUpgrade COMPRESSION = new ChestUpgrade(new ResourceLocation(ID, "compression"));
        public static final List<ChestUpgrade> BUILT_IN = List
            .of(DEPTH, SLOT_EXPANSION, LOCK, BUNDLING, VOID, COMPRESSION);
        private static final List<ChestUpgrade> all = new ArrayList<>(BUILT_IN);

        public static List<ChestUpgrade> values() {
            return java.util.Collections.unmodifiableList(all);
        }
    }

    private static boolean frozen;

    public static Tier registerMaterial(ResourceLocation id) {
        if (frozen || Tier.find(id.toString()) != null)
            throw new IllegalStateException("Cannot register material " + id);
        Tier tier = new Tier(id);
        registerBlocks(tier);
        Tier.all.add(tier);
        return tier;
    }

    public static void registerUpgrade(ChestUpgrade upgrade) {
        if (frozen || Upgrade.all.stream()
            .anyMatch(
                u -> u.getId()
                    .equals(upgrade.getId())))
            throw new IllegalStateException("Cannot register upgrade " + upgrade.getId());
        registerItem(upgrade);
        Upgrade.all.add(upgrade);
    }

    private static void registerItem(ChestUpgrade upgrade) {
        ChestTables.load(upgrade.getId(), false);
        upgrade.item = new ChestItem(
            "upgrade_" + upgrade.getId()
                .getResourcePath(),
            upgrade);
    }

    private static void registerBlocks(Tier tier) {
        tier.wall = register(Part.WALL, tier, "chest_wall_" + tier.key());
        tier.core = register(Part.CORE, tier, "chest_core_" + tier.key());
        OreDictionary.registerOre(WALL, new ItemStack(tier.wall));
    }

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        Configuration config = new Configuration(event.getSuggestedConfigurationFile());
        config.load();
        boolean enableSimpleRecipe = config
            .get(
                "recipes",
                "EnableSimpleRecipe",
                false,
                "Use the original simple recipes instead of GregTech crafting and assembler recipes. Requires restart.")
            .setRequiresMcRestart(true)
            .getBoolean();
        useGregTechRecipes = !enableSimpleRecipe && Loader.isModLoaded("gregtech");
        maxSlots = config.getInt("maxSlots", "chest", 108, 1, 108, "Maximum storage slots.");
        baseSlots = config.getInt("baseSlots", "chest", 27, 1, maxSlots, "Slots without upgrades.");
        maxItems = config
            .getInt("maxItemsPerSlot", "chest", Integer.MAX_VALUE, 1, Integer.MAX_VALUE, "Limit per stored form.");
        acceptTools = config.getBoolean("acceptNonStackables", "chest", true, "Accept non-stackable items.");
        for (int i = 2; i <= 10; i++) depth[i] = config
            .getInt("depthSize" + i, "chest", 1 << (2 * i - 2), 1, Integer.MAX_VALUE, "Stacks per slot.");
        magnetEnabled = config.getBoolean("magnetEnabled", "magnet", true, "Enable magnet walls.");
        maxRadius = config.getInt("magnetMaxRadius", "magnet", 32, 1, 128, "Maximum radius.");
        radius = config.getInt("magnetRadius", "magnet", 8, 1, maxRadius, "Default radius.");
        displayItemFrameStyle = config
            .getBoolean("displayItemFrameStyle", "display", false, "Render 3D blocks front-on on display walls.");
        if (config.hasChanged()) config.save();

        for (Tier tier : Tier.BUILT_IN) registerBlocks(tier);
        for (Part part : Part.values()) {
            if (part.functional()) part.block = register(
                part,
                null,
                "chest_wall_" + part.name()
                    .toLowerCase(java.util.Locale.ROOT));
        }
        Part.MINI.block = register(Part.MINI, Tier.WOOD, "uncolossal_chest");
        for (ChestUpgrade upgrade : Upgrade.BUILT_IN) registerItem(upgrade);
        tool = new ChestItem("material_upgrade_tool", null);
        GameRegistry.registerTileEntity(ChestTile.class, ID + ":member");
        GameRegistry.registerTileEntity(CoreTile.class, ID + ":core");
        GameRegistry.registerTileEntity(PortTile.class, ID + ":interface");
        GameRegistry.registerTileEntity(MiniTile.class, ID + ":mini");
    }

    private static ChestBlock register(Part part, Tier tier, String name) {
        ChestBlock block = new ChestBlock(part, tier, name);
        GameRegistry.registerBlock(block, ChestItemBlock.class, name);
        return block;
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        frozen = true;
        network = NetworkRegistry.INSTANCE.newSimpleChannel(ID);
        network.registerMessage(TableSync.class, TableSync.class, 0, Side.CLIENT);
        network.registerMessage(ChestSync.class, ChestSync.class, 1, Side.CLIENT);
        FMLCommonHandler.instance()
            .bus()
            .register(new TableSync());
        NetworkRegistry.INSTANCE.registerGuiHandler(this, proxy);
        MinecraftForge.EVENT_BUS.register(new DisplayInteraction());
        proxy.init();
        if (!useGregTechRecipes) Recipes.registerSimple();
        ChestAchievements.register();
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        if (useGregTechRecipes) GTRecipes.register();
    }

    @Mod.EventHandler
    public void loaded(FMLLoadCompleteEvent event) {
        CompressionFamilies.INSTANCE.discover();
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        event.registerServerCommand(new BuildCommand());
    }
}
