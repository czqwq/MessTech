/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.sound;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.MovingSound;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.audio.SoundCategory;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraftforge.client.event.sound.SoundLoadEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.WorldEvent;

import org.lwjgl.openal.AL;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.OC2;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.sound.SoundCards;
import li.cil.oc2.sound.SoundMessage;

/** Audio hooks confined to the client thread. Minecraft owns the OpenAL context throughout its lifetime. */
@SideOnly(Side.CLIENT)
public final class SoundPlayer {

    private static final int MAX_STREAMS = 4;
    private static final int MAX_FANS = 8;
    private static final Map<Integer, PlaybackStream> STREAMS = new HashMap<>();
    private static final Map<DeviceTile, Fan> FANS = new WeakHashMap<>();
    private static final ResourceLocation BELL = new ResourceLocation("note.pling");
    private static final ResourceLocation RUNNING = new ResourceLocation("oc2:computer_running");
    private static WeakReference<World> world = new WeakReference<>(null);
    private static WeakReference<World> fanWorld = new WeakReference<>(null);
    private static Object context;
    private static boolean warned;
    private static long lastBell;

    private SoundPlayer() {}

    public static void initialize() {
        SoundMessage.setReceiver(SoundPlayer::receive);
        SoundPlayer player = new SoundPlayer();
        FMLCommonHandler.instance()
            .bus()
            .register(player);
        MinecraftForge.EVENT_BUS.register(player);
    }

    @SubscribeEvent
    public void onSoundReload(SoundLoadEvent event) {
        // 1.7.10 posts this after stopping Paulscode and starting its loader thread. Its old source ids are invalid.
        STREAMS.clear();
        context = null;
        FANS.clear();
        lastBell = 0;
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (!event.world.isRemote) return;
        if (event.world == fanWorld.get()) {
            stopFans(Minecraft.getMinecraft());
            fanWorld.clear();
        }
        if (event.world == world.get()) {
            try {
                releaseStreams();
            } catch (RuntimeException | LinkageError error) {
                onError(error);
            }
            world.clear();
        }
        lastBell = 0;
    }

    public static void bell() {
        long now = System.nanoTime();
        if (lastBell != 0 && now - lastBell < 150_000_000L) return;
        lastBell = now;
        Minecraft.getMinecraft()
            .getSoundHandler()
            .playSound(PositionedSoundRecord.func_147674_a(BELL, 1));
    }

    public static void tickComputer(DeviceTile tile) {
        Minecraft client = Minecraft.getMinecraft();
        if (client.theWorld != fanWorld.get()) {
            stopFans(client);
            fanWorld = new WeakReference<>(client.theWorld);
        }
        Fan fan = FANS.get(tile);
        if (!audible(client, tile)) {
            if (fan != null) {
                FANS.remove(tile);
                fan.stop(client);
            }
            return;
        }
        if (fan != null && !fan.isDonePlaying()) {
            if (fan.grace > 0) {
                fan.grace--;
                return;
            }
            if (client.getSoundHandler()
                .isSoundPlaying(fan)) return;
        }
        if (fan == null && FANS.size() >= MAX_FANS) return;
        if (fan != null) fan.stop(client);
        Fan replacement = new Fan(tile);
        FANS.put(tile, replacement);
        client.getSoundHandler()
            .playSound(replacement);
    }

    private static void stopFans(Minecraft client) {
        for (Fan fan : FANS.values()) fan.stop(client);
        FANS.clear();
    }

    private static boolean audible(Minecraft client, DeviceTile tile) {
        return tile != null && !tile.isInvalid()
            && tile.active()
            && client.theWorld != null
            && tile.getWorldObj() == client.theWorld
            && client.thePlayer != null
            && client.gameSettings.getSoundLevel(SoundCategory.MASTER) > 0
            && client.gameSettings.getSoundLevel(SoundCategory.BLOCKS) > 0
            && client.thePlayer.getDistanceSq(tile.xCoord + 0.5, tile.yCoord + 0.5, tile.zCoord + 0.5) <= 16 * 16
            && client.theWorld.blockExists(tile.xCoord, tile.yCoord, tile.zCoord)
            && client.theWorld.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile;
    }

    private static void receive(int dimension, int id, int x, int y, int z, int rate, byte[] data) {
        Minecraft client = Minecraft.getMinecraft();
        if (client.theWorld == null || client.theWorld.provider.dimensionId != dimension || client.thePlayer == null) {
            return;
        }
        try {
            if (!syncContext(client)) return;
            PlaybackStream stream = STREAMS.get(id);
            if (stream != null && rate != stream.rate) {
                STREAMS.remove(id);
                stream.release();
                stream = null;
            }
            if (rate == 0 || data.length == 0
                || client.gameSettings.getSoundLevel(SoundCategory.MASTER) <= 0
                || client.gameSettings.getSoundLevel(SoundCategory.RECORDS) <= 0
                || client.thePlayer.getDistanceSq(x + 0.5, y + 0.5, z + 0.5)
                    > SoundCards.AUDIBLE_DISTANCE * SoundCards.AUDIBLE_DISTANCE)
                return;
            if (stream == null) {
                if (STREAMS.size() >= MAX_STREAMS && !reclaimIdle()) return;
                stream = PlaybackStream.create(rate);
                if (stream == null) return;
                STREAMS.put(id, stream);
            }
            stream.enqueue(x + 0.5f, y + 0.5f, z + 0.5f, data);
        } catch (RuntimeException | LinkageError error) {
            onError(error);
        }
    }

    private static boolean reclaimIdle() {
        Iterator<PlaybackStream> it = STREAMS.values()
            .iterator();
        while (it.hasNext()) {
            PlaybackStream stream = it.next();
            if (stream.idle()) {
                it.remove();
                stream.release();
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft client = Minecraft.getMinecraft();
        if (client.theWorld == null && !FANS.isEmpty()) stopFans(client);
        if (STREAMS.isEmpty()) return;
        try {
            if (!syncContext(client)) return;
            long now = System.nanoTime();
            boolean paused = client.isGamePaused();
            float gain = client.gameSettings.getSoundLevel(SoundCategory.MASTER) > 0
                ? client.gameSettings.getSoundLevel(SoundCategory.RECORDS)
                : 0;
            Iterator<PlaybackStream> iterator = STREAMS.values()
                .iterator();
            while (iterator.hasNext()) {
                PlaybackStream stream = iterator.next();
                if (!stream
                    .tick(now, paused, gain, client.thePlayer.posX, client.thePlayer.posY, client.thePlayer.posZ)) {
                    iterator.remove();
                    stream.release();
                }
            }
        } catch (RuntimeException | LinkageError error) {
            onError(error);
        }
    }

    private static void releaseStreams() {
        try {
            if (!STREAMS.isEmpty() && AL.isCreated() && context == AL.getContext()) {
                for (PlaybackStream stream : STREAMS.values()) stream.release();
            }
        } finally {
            STREAMS.clear();
        }
    }

    private static boolean syncContext(Minecraft client) {
        Object current = AL.isCreated() ? AL.getContext() : null;
        if (current != context) {
            // A resource reload destroys the old context. Deleting its source ids on a new one could stop vanilla
            // audio.
            STREAMS.clear();
            context = current;
        }
        if (client.theWorld == null || client.thePlayer == null || world.get() != client.theWorld) {
            releaseStreams();
            world = new WeakReference<>(client.theWorld);
        }
        return current != null && client.theWorld != null && client.thePlayer != null;
    }

    private static void onError(Throwable error) {
        if (!warned) {
            warned = true;
            OC2.LOG.warn("Unable to play OC2 sound card audio with the current OpenAL backend", error);
        }
        try {
            releaseStreams();
        } catch (RuntimeException | LinkageError ignored) {
            // The context may have already been destroyed.
        }
    }

    private static final class Fan extends MovingSound {

        private final WeakReference<DeviceTile> target;
        private int grace = 20;

        Fan(DeviceTile tile) {
            super(RUNNING);
            target = new WeakReference<>(tile);
            xPosF = tile.xCoord + 0.5f;
            yPosF = tile.yCoord + 0.5f;
            zPosF = tile.zCoord + 0.5f;
            repeat = true;
            // 1.7.10 drops sources starting at zero volume.
            volume = 1f / 40;
        }

        void stop(Minecraft client) {
            donePlaying = true;
            client.getSoundHandler()
                .stopSound(this);
        }

        @Override
        public void update() {
            DeviceTile tile = target.get();
            if (donePlaying || !audible(Minecraft.getMinecraft(), tile)) {
                donePlaying = true;
                if (tile != null) FANS.remove(tile, this);
            } else {
                volume = Math.min(1, volume + 1f / 40);
            }
        }
    }
}
