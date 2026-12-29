package com.MessTech.init;

import static com.MessTech.init.MessTech.MT_LOG;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;

import com.MessTech.common.block.MTBlocks;
import com.MessTech.common.command.MTCommand;
import com.MessTech.common.command.MTGoUpFlight;
import com.MessTech.common.command.MTProfileCachedCommand;
import com.MessTech.common.command.alias.MTCommandAliasRegistry;
import com.MessTech.common.container.ContainerUltimatePatternTerminal;
import com.MessTech.common.entity.MTEntityDEBlast;
import com.MessTech.common.entity.MTEntityPiggy;
import com.MessTech.common.entity.MTEntityVoidstarArrow;
import com.MessTech.common.galacticraft.MTGalacticraftSpaceHandler;
import com.MessTech.common.items.MEInfiniteDiskCellHandler;
import com.MessTech.common.items.MEOreStorageDiskCellHandler;
import com.MessTech.common.items.MTAngelWingsFlight;
import com.MessTech.common.items.MTItems;
import com.MessTech.common.machine.MTMiningPlantRegistry;
import com.MessTech.common.machine.loaders.MTMachineLoader;
import com.MessTech.common.machine.steam.MTSteamCommand;
import com.MessTech.common.machine.steam.MTSteamGoggles;
import com.MessTech.common.machine.steam.MTSteamGogglesSync;
import com.MessTech.common.network.MTNetwork;
import com.MessTech.common.parts.PartUltimatePatternTerminal;
import com.MessTech.common.potion.MTSustenanceEffects;
import com.MessTech.common.process.MTProcessHandler;
import com.MessTech.common.recipe.MTAssemblyLineProbe;
import com.MessTech.common.recipe.MTChemicalTwisterRecipes;
import com.MessTech.common.recipe.MTCombProcessingRecipes;
import com.MessTech.common.recipe.MTRecipeMaps;
import com.MessTech.common.recipe.MTVendingMachineRecipes;
import com.MessTech.common.recipe.RecipeMessFood;
import com.MessTech.common.thaumcraft.MTThaumcraftResearch;
import com.MessTech.common.util.MTKillBase;
import com.gtnewhorizon.gtnhlib.config.ConfigException;
import com.gtnewhorizon.gtnhlib.config.ConfigurationManager;

import appeng.api.parts.IPart;
import appeng.container.ContainerOpenContext;
import appeng.util.Platform;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.common.network.IGuiHandler;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.relauncher.FMLLaunchHandler;
import cpw.mods.fml.relauncher.Side;
import gregtech.api.enums.Mods;

public class CommonProxy implements IGuiHandler {

    public void previewMachineLink(net.minecraft.nbt.NBTTagCompound tag) {}

    /**
     * GUI id of the Ultimate Pattern Terminal, handed to {@code EntityPlayer#openGui}. The part's side is packed into
     * the
     * bits above the id: Forge's GUI handler only gets the cable bus' coordinates, and the terminal is one part among
     * six.
     */
    public static final int GUI_ULTIMATE_PATTERN_TERMINAL = 20;

    /** The GUI id to open {@code side} of the Ultimate Pattern Terminal's cable bus with. */
    public static int ultimatePatternTerminalGuiId(ForgeDirection side) {
        return GUI_ULTIMATE_PATTERN_TERMINAL | (side.ordinal() << 8);
    }

    /** The side packed into a GUI id by {@link #ultimatePatternTerminalGuiId}. */
    public static ForgeDirection ultimatePatternTerminalSide(int guiId) {
        return ForgeDirection.getOrientation((guiId >> 8) & 7);
    }

    /**
     * Opens the game console's window (see {@code GuiGameConsole}). Purely local - the DOOM engine lives on the
     * client's
     * machine, with no inventory, tile entity or server state - so this is a no-op on the server, implemented only by
     * {@link ClientProxy}.
     */
    public void openGameConsole(EntityPlayer player) {
        // Server side: nothing to do, by design.
    }

    public void preInit(FMLPreInitializationEvent event) {
        try {
            ConfigurationManager.registerConfig(Config.class);
        } catch (ConfigException e) {
            throw new RuntimeException("Failed to register the MessTech configuration", e);
        }
        if (Loader.isModLoaded("extendedheight")) MinecraftForge.EVENT_BUS.register(new MTWorldHeight());
        else MTHeightCompatibility.register();
        MTNetwork.register();
        NetworkRegistry.INSTANCE.registerGuiHandler(MessTech.instance, this);
        MTItems.registerItems();
        MTSteamGoggles.register();
        MTSteamGogglesSync.register();
        MTAngelWingsFlight.init();
        com.MessTech.common.conduit.MTEssentiaConduits.preInit();

        // Ultra dense AE2 cables (items only; the controller blocks are registered with the other blocks). See
        // docs/ultra-ae2.md.
        com.MessTech.common.ae2.MTUltraAeContent.preInit();
        // The thrown "A Piggy" (ids are per mod, so this mod's single entity is id 0).
        MTEntityPiggy.register();
        // The arrow of the Voidstar Piercer (id 1): straight flight, trail and the tunnel of an impact.
        MTEntityVoidstarArrow.register();
        // The DE explosion fireball (id 2), the visible half of MTExplosionDE / the reactor explosion port. No renderer
        // of
        // its own - MTDEBlastRenderer draws every live one in the world pass.
        MTEntityDEBlast.register();
        // The true kill ladder (MTPiggyKill / MTBowKill) must know whether a death path really ran: watches the death
        // event.
        MTKillBase.init();
        MTProcessHandler.init();
        // Galacticraft rockets climb at 1 block per tick at most, so this only fires for a player thrown up at 256
        // blocks/s
        // or more (see MTGalacticraftSpaceHandler).
        MTGalacticraftSpaceHandler.init();
        // /messtech GoUp's flight: drives the server entity and pins the client with setPositionAndUpdate's packets, so
        // it
        // needs no client-side counterpart.
        MTGoUpFlight.init();
        if (Loader.isModLoaded("Torcherino")) {
            MT_LOG.info("拿火把捅你皮撅子");
        }
        if (Loader.isModLoaded("EZMiner")) {
            MT_LOG.info("别把家拆了哦");
        }
        if (Loader.isModLoaded("123Technology")) {
            MT_LOG.info("检测到123整活科技!前面忘了中间忘了后面忘了,反正艾萨天下无敌啊!");
        }
        if (Loader.isModLoaded("EZNuclear")) {
            MT_LOG.info("核电轻而易举啊!");
        }
    }

    public void init(FMLInitializationEvent event) {
        MT_LOG.info("I'm a info here watching you");
        appeng.api.AEApi.instance()
            .registries()
            .cell()
            .addCellHandler(new MEOreStorageDiskCellHandler());
        appeng.api.AEApi.instance()
            .registries()
            .cell()
            .addCellHandler(new MEInfiniteDiskCellHandler());
        RecipeMessFood.register();
        MTItems.angelWings.registerRecipes();
    }

    public void updateAngelWingsFlight(int entityId, boolean flying) {}

    public void postInit(FMLPostInitializationEvent event) {
        MTSustenanceEffects.register();
        MT_LOG.info("Loading Machine!");
        MTBlocks.registerBlocks();
        MTMachineLoader.loadMachines();
        // Thaumcraft's own research is registered in its postInit, which this mod loads after (required-after in @Mod);
        // the tab therefore goes in only now, after the machines exist.
        MTThaumcraftResearch.registerCategory();
        MTThaumcraftResearch.registerResearches();
        MT_LOG.info("Ciallo～(∠・ω< )⌒★");
        MTChemicalTwisterRecipes.loadRecipePostInit();
    }

    public void serverStarting(FMLServerStartingEvent event) {
        MTSustenanceEffects.verifyRegistration();
        MT_LOG.debug("Hello the mess world!");
        // /messtech - see MTCommand. Commands belong to this event, not to preInit.
        event.registerServerCommand(new MTCommand());
        event.registerServerCommand(new MTSteamCommand());
        // /pfc - the online-mode session cache ported from ProfileCached. The cache only exists on the dedicated
        // server (the session service is replaced there by MixinMinecraftServer_ProfileCached), so the command is not
        // registered on a client's integrated server.
        if (FMLLaunchHandler.side() == Side.SERVER) {
            event.registerServerCommand(new MTProfileCachedCommand());
            // The ported mod's startup notice: offline-mode logins never call hasJoinedServer, so an enabled cache
            // simply stays empty there.
            final MinecraftServer server = MinecraftServer.getServer();
            if (server != null && !server.isServerInOnlineMode() && Config.profilecached.ENABLED) {
                MT_LOG.warn(
                    "ProfileCached session cache is enabled but online-mode is off: logins are not validated, so the cache stays empty.");
            }
        }
    }

    @Override
    public Object getServerGuiElement(int ID, EntityPlayer player, World world, int x, int y, int z) {
        if ((ID & 0xFF) != GUI_ULTIMATE_PATTERN_TERMINAL) {
            return null;
        }

        final ForgeDirection side = ultimatePatternTerminalSide(ID);
        final IPart part = Platform.getPartFromTE(world.getTileEntity(x, y, z), side);
        if (!(part instanceof PartUltimatePatternTerminal terminal)) {
            return null;
        }

        // AE only fills the open context in Platform#openGUI, and its middle-click "how many to craft" path on the
        // blank
        // pattern slot reads it, so a GUI opened through Forge's IGuiHandler has to set it itself.
        final ContainerOpenContext context = new ContainerOpenContext(terminal);
        context.setWorld(world);
        context.setX(x);
        context.setY(y);
        context.setZ(z);
        context.setSide(side);

        final ContainerUltimatePatternTerminal container = new ContainerUltimatePatternTerminal(
            player.inventory,
            terminal);
        container.setOpenContext(context);
        return container;
    }

    @Override
    public Object getClientGuiElement(int ID, EntityPlayer player, World world, int x, int y, int z) {
        return null;
    }

    public void serverStarted(FMLServerStartedEvent event) {
        // /addAlias and the top-level aliases from config/commandaliases.txt (CommandAlias port). This waits until
        // every
        // mod's normal server command is registered, which lets us detect root conflicts instead of overwriting them.
        MTCommandAliasRegistry.registerCommands(MinecraftServer.getServer());
        // The same late pools the client builds on its first tick (MTClientRecipePools); a remote client has no server
        // events, so it needs that client-side pass.
        MTRecipeMaps.populateNanoScaleFoundryRecipes();
        MTRecipeMaps.populateOneStepCircuitPoolRecipes();
        // BEC recipes are registered by GT5U's postload recipe loader.
        MTRecipeMaps.populateBosesCraftingArrayRecipes();
        // The QFT pool is filled while the GT recipe loaders run, i.e. possibly after our postInit.
        MTRecipeMaps.populateQftProbabilityDestroyerRecipes();
        // The comb processing pool is converted from the large chemical reactor comb recipes; a loader that only ran
        // after the FMLLoadComplete pass would be missed, so the converter is re-run here as well (it is re-runnable).
        MTCombProcessingRecipes.populateCombProcessingRecipes();
        // Same for the Assembly Factory's Assembly Line pool: it is built from GT's Assembly Line definitions, which
        // other
        // mods (TST's circuit lines, for one) only finish registering in their own postInit.
        MTRecipeMaps.populateAssFactoryAssemblyLineRecipes();
        // Same again for the Vending Machine: it reads its trade database in its own FMLServerStartingEvent handler, so
        // the
        // piggy trade can only be merged in after that (see MTVendingMachineRecipes). The machine is optional, so its
        // classes must not be touched without it.
        if (Mods.VendingMachine.isModLoaded()) {
            MTVendingMachineRecipes.register();
        }
        // Dev regression probe: no-op unless a `messtech-probe.enabled` marker file sits in the working directory. It
        // re-runs the Assembly Line pool, exercises conflict circuits through a Crafting Input Buffer and the Wetware
        // Mainframe recipe family, then shuts the server down (see MTAssemblyLineProbe).
        MTAssemblyLineProbe.runIfRequested();
    }

    public void serverStopped(FMLServerStoppedEvent event) {
        // The mining plant list behind /messtech infiore is static state keyed by dimension and coordinates: it belongs
        // to the world that is shutting down and must not leak into the next one loaded by this JVM.
        MTMiningPlantRegistry.clear();
    }
}
