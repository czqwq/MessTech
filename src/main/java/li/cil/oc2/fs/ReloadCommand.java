/* SPDX-License-Identifier: MIT */

package li.cil.oc2.fs;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.IntSupplier;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraftforge.common.util.FakePlayer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import li.cil.oc2.media.MediaImages;
import li.cil.oc2.media.MediaSync;

/** One command per server. Never read a large pack or image on the tick thread during a reload. */
public final class ReloadCommand extends CommandBase {

    private static final Logger LOG = LogManager.getLogger("oc2/Reload");
    private static final String PREFIX = "commands.oc2.reload.";
    private static ReloadCommand active;

    private final File configDirectory;
    private FutureTask<IntSupplier> pending;
    private ICommandSender recipient;
    private String target;

    private ReloadCommand(File configDirectory) {
        this.configDirectory = configDirectory;
    }

    static void start(FMLServerStartingEvent event, File configDirectory) {
        stop();
        active = new ReloadCommand(configDirectory);
        event.registerServerCommand(active);
        FMLCommonHandler.instance()
            .bus()
            .register(active);
    }

    static void stop() {
        ReloadCommand old = active;
        if (old == null) return;
        active = null;
        FMLCommonHandler.instance()
            .bus()
            .unregister(old);
        if (old.pending != null) old.pending.cancel(true);
        old.pending = null;
        old.recipient = null;
    }

    @Override
    public String getCommandName() {
        return "oc2reload";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return PREFIX + "usage";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 4;
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return !(sender instanceof FakePlayer) && super.canCommandSenderUseCommand(sender);
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        return args.length == 1 ? getListOfStringsMatchingLastWord(args, "scripts", "media") : null;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args.length != 1 || !("scripts".equals(args[0]) || "media".equals(args[0]))) {
            throw new WrongUsageException(getCommandUsage(sender));
        }
        if (active != this || pending != null) throw new CommandException(PREFIX + "busy");
        target = args[0];
        recipient = sender;
        final File directory = configDirectory;
        final boolean scripts = "scripts".equals(target);
        pending = new FutureTask<>(() -> scripts ? BuiltinFileSystem.prepareReload(directory) : prepareMedia());
        Thread worker = new Thread(pending, "OC2-" + target + "-reload");
        worker.setDaemon(true);
        worker.start();
        sender.addChatMessage(new ChatComponentTranslation(PREFIX + "started"));
    }

    private static IntSupplier prepareMedia() throws IOException {
        List<MediaImages.Descriptor> catalog = MediaSync.scan();
        return () -> MediaSync.publish(catalog);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || active != this || pending == null || !pending.isDone()) return;
        ICommandSender sender = recipient;
        FutureTask<IntSupplier> task = pending;
        pending = null;
        recipient = null;
        ChatComponentTranslation response;
        try {
            int count = task.get()
                .getAsInt();
            LOG.info("Reloaded OC2 {} ({} entries)", target, count);
            response = new ChatComponentTranslation(PREFIX + target, count);
        } catch (ExecutionException | RuntimeException e) {
            LOG.error("Failed to reload OC2 " + target, e);
            response = new ChatComponentTranslation(PREFIX + "failed");
        } catch (InterruptedException e) {
            Thread.currentThread()
                .interrupt();
            return;
        }
        if (sender instanceof EntityPlayerMP player
            && (player.playerNetServerHandler == null || !player.playerNetServerHandler.netManager.isChannelOpen()))
            return;
        sender.addChatMessage(response);
    }
}
