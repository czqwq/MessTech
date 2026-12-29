package com.MessTech.init;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.MathHelper;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraft.world.storage.SaveHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.ChunkDataEvent;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.StartupQuery;
import cpw.mods.fml.common.ZipperUtil;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import io.github.extendedheight.api.HeightRange;

/** A confirmed 256-block view of one fixed-height Anvil save. Never persisted as a global opt-in. */
public final class MTHeightCompatibility {

    public interface Save {

        MTHeightCompatibility messtech$heightSession();
    }

    public interface Storage {

        void messtech$storeHiddenHeight(MTHeightChunk hidden);

        MTHeightChunk messtech$hiddenHeight();
    }

    private static final String TABLE = "ExtendedHeight";
    private final NBTTagList heights;
    private final Set<Integer> dimensions = new HashSet<>();

    private MTHeightCompatibility(NBTTagList heights) {
        this.heights = (NBTTagList) heights.copy();
        for (int i = 0; i < heights.tagCount(); ++i) {
            NBTTagCompound entry = heights.getCompoundTagAt(i);
            if (!entry.hasKey("Dim", 3) || !entry.hasKey("MinY", 3)
                || !entry.hasKey("MaxY", 3)
                || HeightRange.validate(entry.getInteger("MinY"), entry.getInteger("MaxY")) != null
                || !dimensions.add(entry.getInteger("Dim"))) {
                throw new IllegalArgumentException("Invalid ExtendedHeight entry " + i);
            }
        }
    }

    static MTHeightCompatibility readTable(NBTTagCompound data) {
        if (data.hasKey("ExtendedHeightCubic")) throw new IllegalArgumentException("Cubic storage");
        if (!data.hasKey(TABLE)) return null;
        NBTTagList list = data.getTagList(TABLE, 10);
        if (list.tagCount() == 0) throw new IllegalArgumentException("Missing height ranges");
        return new MTHeightCompatibility(list);
    }

    public static MTHeightCompatibility open(SaveHandler handler, NBTTagCompound data) {
        // SaveHandler catches ordinary exceptions and retries level.dat_old. Only StartupQuery.abort stops both.
        try {
            MTHeightCompatibility session = readTable(data);
            if (session == null) return null;
            if (!StartupQuery.confirm(message("confirm"))) StartupQuery.abort();
            Path backup = backup(
                handler.getWorldDirectory()
                    .toPath());
            MessTech.LOG
                .warn("Using Y=0..255 compatibility mode for {}. Backup saved to {}", session.dimensions, backup);
            return session;
        } catch (StartupQuery.AbortedException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            MessTech.LOG.error("Cannot open extended save safely", e);
            StartupQuery.notify(message(e instanceof IllegalArgumentException ? "unsupported" : "backup_failed"));
            StartupQuery.abort();
            return null;
        }
    }

    private static String message(String key) {
        return StatCollector.translateToLocal("messtech.height." + key)
            .replace("\\n", "\n");
    }

    static Path backup(Path directory) throws IOException {
        Path save = directory.toRealPath();
        Path temp = Files.createTempFile(save.getParent(), save.getFileName() + "-before-height-compat-", ".tmp");
        try {
            ZipperUtil.zip(save.toFile(), temp.toFile());
            String name = temp.getFileName()
                .toString();
            return Files.move(temp, temp.resolveSibling(name.substring(0, name.length() - 4) + ".zip"));
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public void writeTable(NBTTagCompound data) {
        data.setTag(TABLE, heights.copy());
    }

    public static boolean active(World world) {
        if (!(world.getSaveHandler() instanceof Save save)) return false;
        MTHeightCompatibility session = save.messtech$heightSession();
        return session != null && session.dimensions.contains(world.provider.dimensionId);
    }

    public static void register() {
        Events events = new Events();
        MinecraftForge.EVENT_BUS.register(events);
        FMLCommonHandler.instance()
            .bus()
            .register(events);
    }

    public static final class Events {

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void save(ChunkDataEvent.Save event) {
            MTHeightChunk hidden = ((Storage) event.getChunk()).messtech$hiddenHeight();
            if (hidden != null) hidden.merge(
                event.getData()
                    .getCompoundTag("Level"));
        }

        @SubscribeEvent
        public void login(PlayerEvent.PlayerLoggedInEvent event) {
            if (!(event.player instanceof EntityPlayerMP player) || !active(player.worldObj)
                || player.posY >= 0 && player.posY < 256) return;
            if (land(player, MathHelper.floor_double(player.posX), MathHelper.floor_double(player.posZ))) return;
            ChunkCoordinates spawn = player.worldObj.getSpawnPoint();
            if (!land(player, spawn.posX, spawn.posZ)) {
                MessTech.LOG.warn("No safe landing at player position or spawn for {}", player.getCommandSenderName());
            }
        }

        private static boolean land(EntityPlayerMP player, int x, int z) {
            World world = player.worldObj;
            for (int y = 254; y > 0; --y) {
                if (!World.doesBlockHaveSolidTopSurface(world, x, y - 1, z) || !world.isAirBlock(x, y, z)
                    || !world.isAirBlock(x, y + 1, z)) continue;
                player.motionY = 0;
                player.fallDistance = 0;
                player.setPositionAndUpdate(x + 0.5, y, z + 0.5);
                return true;
            }
            return false;
        }
    }
}
