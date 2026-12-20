/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.vanilla;

import java.io.IOException;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.block.BlockJukebox.TileEntityJukebox;
import net.minecraft.item.Item;
import net.minecraft.item.ItemRecord;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import li.cil.oc2.MachineHost;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcMethod;

@IODeviceDescription(name = "JUKEBX")
public final class JukeboxDevice extends VanillaDevice<TileEntityJukebox> {

    // Vanilla stores only the disc. Track replacements by reference even if the same song is restarted.
    private static final Map<TileEntityJukebox, Playback> PLAYBACK = new WeakHashMap<>();

    JukeboxDevice(MachineHost host, TileEntityJukebox jukebox, ForgeDirection side) {
        super(host, jukebox, side);
        observe(jukebox);
    }

    @RpcMethod
    public boolean isPlaying() {
        return observe(tile()).elapsed() >= 0;
    }

    @RpcMethod
    public String getSong() {
        return observe(tile()).song;
    }

    @RpcMethod
    public int getSongLength() {
        return observe(tile()).duration;
    }

    @RpcMethod
    public int getElapsed() {
        return Math.max(0, observe(tile()).elapsed());
    }

    @IOCallback(1)
    public void isPlaying(IOOutputStream out) throws IOException {
        out.writeU8(isPlaying() ? 1 : 0);
    }

    @IOCallback(2)
    public void getSong(IOOutputStream out) throws IOException {
        writeText(out, getSong());
    }

    @IOCallback(3)
    public void getSongLength(IOOutputStream out) throws IOException {
        out.writeU16(Math.min(getSongLength(), 0xFFFF));
    }

    @IOCallback(4)
    public void getElapsed(IOOutputStream out) throws IOException {
        out.writeU16(Math.min(getElapsed(), 0xFFFF));
    }

    private static Playback observe(TileEntityJukebox jukebox) {
        Playback playback = PLAYBACK.computeIfAbsent(jukebox, ignored -> new Playback());
        playback.update(jukebox);
        return playback;
    }

    private static final class Playback {

        private ItemStack disc;
        private String song;
        private int duration;
        private long started;
        private long now;

        void update(TileEntityJukebox jukebox) {
            now = jukebox.getWorldObj()
                .getTotalWorldTime();
            ItemStack current = jukebox.func_145856_a();
            if (disc == current) return;
            disc = current;
            started = now;
            song = null;
            duration = 0;
            if (current == null || !(current.getItem() instanceof ItemRecord record)) return;
            String name = Item.itemRegistry.getNameForObject(record);
            if (name != null && name.startsWith("minecraft:record_")) {
                song = "minecraft:" + record.recordName;
                duration = durationSeconds(record.recordName) * 20;
            } else {
                song = name;
            }
        }

        int elapsed() {
            long elapsed = now - started;
            return elapsed >= 0 && elapsed < duration ? (int) elapsed : -1;
        }
    }

    // Whole seconds of vanilla 1.7.10 sounds/records/<name>.ogg, final Ogg granule / Vorbis sample rate.
    static int durationSeconds(String name) {
        return switch (name) {
            case "13" -> 178;
            case "cat", "chirp" -> 185;
            case "blocks" -> 345;
            case "far" -> 174;
            case "mall" -> 197;
            case "mellohi" -> 96;
            case "stal" -> 150;
            case "strad" -> 188;
            case "ward" -> 251;
            case "11" -> 71;
            case "wait" -> 237;
            default -> 0;
        };
    }

    public static final class Events {

        // Observe an insertion even if the cable is connected later. Only actual disc changes start the clock.
        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void onInsert(PlayerInteractEvent event) {
            if (event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK || event.useItem == Event.Result.DENY
                || !(event.world instanceof WorldServer world)) return;
            ItemStack stack = event.entityPlayer.getCurrentEquippedItem();
            if (stack == null || !(stack.getItem() instanceof ItemRecord)
                || !world.blockExists(event.x, event.y, event.z)) return;
            if (world.getTileEntity(event.x, event.y, event.z) instanceof TileEntityJukebox jukebox) observe(jukebox);
        }

        @SubscribeEvent
        public void onTick(TickEvent.ServerTickEvent event) {
            if (event.phase != TickEvent.Phase.END || PLAYBACK.isEmpty()) return;
            Iterator<Map.Entry<TileEntityJukebox, Playback>> iterator = PLAYBACK.entrySet()
                .iterator();
            while (iterator.hasNext()) {
                Map.Entry<TileEntityJukebox, Playback> entry = iterator.next();
                TileEntityJukebox jukebox = entry.getKey();
                World world = jukebox.getWorldObj();
                if (jukebox.isInvalid() || world == null
                    || !world.blockExists(jukebox.xCoord, jukebox.yCoord, jukebox.zCoord)) {
                    iterator.remove();
                } else {
                    entry.getValue()
                        .update(jukebox);
                }
            }
        }
    }
}
