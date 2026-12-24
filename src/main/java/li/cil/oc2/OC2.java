/* SPDX-License-Identifier: MIT */

package li.cil.oc2;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.world.WorldEvent;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.NetworkRegistry;
import li.cil.oc2.bus.BusCable;
import li.cil.oc2.device.vanilla.VanillaDevices;
import li.cil.oc2.energy.Energy;
import li.cil.oc2.entity.CatBehavior;
import li.cil.oc2.ethernet.NetworkDevices;
import li.cil.oc2.filecard.FileCard;
import li.cil.oc2.fs.BuiltinFileSystem;
import li.cil.oc2.inet.InternetGateway;
import li.cil.oc2.integration.computercraft.ComputerCraft;
import li.cil.oc2.integration.oc.OCWrench;
import li.cil.oc2.media.MediaImages;
import li.cil.oc2.media.MediaSync;
import li.cil.oc2.net.Packets;
import li.cil.oc2.projector.ProjectorDevices;
import li.cil.oc2.recipe.Recipes;
import li.cil.oc2.robot.RobotEntity;
import li.cil.oc2.sound.SoundCards;
import li.cil.oc2.storage.MediaState;
import li.cil.oc2.vm.VirtualMachine;

@Mod(
    modid = OC2.MOD_ID,
    name = "OpenComputers II",
    version = OC2.VERSION,
    acceptableRemoteVersions = "[" + OC2.VERSION + "]",
    acceptedMinecraftVersions = "[1.7.10]",
    dependencies = "after:OpenComputers;after:computronics;after:IC2;after:ComputerCraft")
public final class OC2 {

    public static final String MOD_ID = "oc2";
    public static final String VERSION = "1.1.0-mc1.7.10";
    public static final Logger LOG = LogManager.getLogger(MOD_ID);

    @Mod.Instance(MOD_ID)
    public static OC2 INSTANCE;
    @SidedProxy(clientSide = "li.cil.oc2.client.ClientProxy", serverSide = "li.cil.oc2.CommonProxy")
    public static CommonProxy PROXY;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        Config.load(event.getSuggestedConfigurationFile());
        MediaImages.initialize(event.getModConfigurationDirectory());
        BuiltinFileSystem.initialize(event.getModConfigurationDirectory());
        Content.register();
        RobotEntity.register();
        Packets.initialize();
        MediaSync.register();
        BusCable.initialize();
        ProjectorDevices.initialize();
        SoundCards.initialize();
        FileCard.initialize();
        NetworkRegistry.INSTANCE.registerGuiHandler(this, PROXY);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        Recipes.register();
        MediaState.initialize();
        Energy.initialize();
        CatBehavior.initialize();
        OCWrench.initialize();
        ComputerCraft.initialize();
        VanillaDevices.initialize();
        InternetGateway.initialize();
        PROXY.init();
    }

    @SubscribeEvent
    public void worldUnloaded(WorldEvent.Unload event) {
        if (!event.world.isRemote) VirtualMachine.unload(event.world);
    }

    @Mod.EventHandler
    public void starting(FMLServerStartingEvent event) {
        BuiltinFileSystem.serverStarted(event);
    }

    @Mod.EventHandler
    public void stopped(FMLServerStoppedEvent event) {
        VirtualMachine.shutdownWorkers();
        BuiltinFileSystem.serverStopped();
        FileCard.shutdown();
        SoundCards.shutdown();
        ProjectorDevices.shutdown();
        InternetGateway.shutdown();
        NetworkDevices.shutdown();
        Packets.shutdown();
    }

    public static boolean canAccess(UUID owner, EntityPlayer player) {
        return player != null && !player.isDead
            && (!Config.ownerOnly || owner == null
                || owner.equals(player.getUniqueID())
                || !(player instanceof FakePlayer) && player.canCommandSenderUseCommand(2, "oc2"));
    }

    public static void open(MachineHost host, EntityPlayer player, boolean terminal) {
        if (host.world() == null || host.world().isRemote || !host.canUse(player)) return;
        if (host instanceof RobotEntity robot) {
            player.openGui(INSTANCE, terminal ? 3 : 2, host.world(), robot.getEntityId(), 0, 0);
        } else {
            player.openGui(INSTANCE, terminal ? 1 : 0, host.world(), host.x(), host.y(), host.z());
        }
    }
}
