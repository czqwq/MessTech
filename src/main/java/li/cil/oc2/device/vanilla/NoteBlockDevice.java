/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.vanilla;

import java.io.IOException;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.init.Blocks;
import net.minecraft.network.play.server.S24PacketBlockAction;
import net.minecraft.tileentity.TileEntityNote;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.NoteBlockEvent;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import li.cil.oc2.MachineHost;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcMethod;

@IODeviceDescription(name = "NOTE")
public final class NoteBlockDevice extends VanillaDevice<TileEntityNote> {

    // Order matches NoteBlockEvent.Instrument and the vanilla block event IDs in TileEntityNote.triggerNote.
    private static final String[] INSTRUMENTS = { "harp", "basedrum", "snare", "hat", "bass" };
    private static final Map<TileEntityNote, Tuning> OVERRIDES = new WeakHashMap<>();

    NoteBlockDevice(MachineHost host, TileEntityNote note, ForgeDirection side) {
        super(host, note, side);
    }

    @RpcMethod
    public int getNote() {
        return tile().note;
    }

    @RpcMethod(parameters = "note")
    public void setNote(int note) {
        if (note < 0 || note > 24) throw new IllegalArgumentException("note must be between 0 and 24");
        tune(tile(), note);
    }

    private void tune(TileEntityNote target, int note) {
        byte old = target.note;
        if (old == note) return;
        target.note = (byte) note;
        if (!ForgeHooks.onNoteChange(target, old)) throw new IllegalStateException("note change denied");
        markChanged(target);
    }

    // OC1's DriverNoteBlock indexes pitches from 1. OC2 addresses the underlying 0-based notes.
    @RpcMethod
    public int getPitch() {
        return getNote() + 1;
    }

    @RpcMethod(parameters = "value")
    public boolean setPitch(int value) {
        setNote(toNote(value));
        return true;
    }

    @RpcMethod
    public boolean trigger() {
        return trigger(null);
    }

    @RpcMethod(parameters = "pitch")
    public boolean trigger(Integer pitch) {
        TileEntityNote target = tile();
        if (pitch != null) tune(target, toNote(pitch));
        World world = target.getWorldObj();
        if (target.isInvalid() || !world.blockExists(x, y, z)
            || world.getTileEntity(x, y, z) != target
            || world.getBlock(x, y + 1, z)
                .getMaterial() != Material.air)
            return false;
        target.triggerNote(world, x, y, z);
        return true;
    }

    static int toNote(int pitch) {
        if (pitch < 1 || pitch > 25) throw new IllegalArgumentException("invalid pitch");
        return pitch - 1;
    }

    @RpcMethod
    public String getInstrument() {
        TileEntityNote target = tile();
        Tuning tuning = currentTuning(target);
        return INSTRUMENTS[tuning == null ? naturalInstrument(target) : tuning.instrument];
    }

    @RpcMethod(parameters = "instrument")
    public void setInstrument(String instrument) {
        for (int id = 0; id < INSTRUMENTS.length; id++) {
            if (INSTRUMENTS[id].equals(instrument)) {
                TileEntityNote target = tile();
                if (id == naturalInstrument(target)) OVERRIDES.remove(target);
                else OVERRIDES.put(target, new Tuning(target, id));
                return;
            }
        }
        throw new IllegalArgumentException("expected harp, basedrum, snare, hat or bass");
    }

    @IOCallback(1)
    public void getNote(IOOutputStream out) throws IOException {
        out.writeU8(getNote());
    }

    @IOCallback(2)
    public void setNote(IOInputStream in) throws IOException {
        setNote(in.readU8());
    }

    @IOCallback(3)
    public void getInstrument(IOOutputStream out) throws IOException {
        out.writeString(getInstrument());
    }

    @IOCallback(4)
    public void setInstrument(IOInputStream in) throws IOException {
        setInstrument(in.readString());
    }

    private static int naturalInstrument(TileEntityNote target) {
        Material material = target.getWorldObj()
            .getBlock(target.xCoord, target.yCoord - 1, target.zCoord)
            .getMaterial();
        if (material == Material.rock) return 1;
        if (material == Material.sand) return 2;
        if (material == Material.glass) return 3;
        if (material == Material.wood) return 4;
        return 0;
    }

    private static Tuning currentTuning(TileEntityNote target) {
        Tuning tuning = OVERRIDES.get(target);
        if (tuning != null && !tuning.matches(target)) {
            OVERRIDES.remove(target);
            return null;
        }
        return tuning;
    }

    private static final class Tuning {

        final Block support;
        final int metadata;
        final int instrument;

        Tuning(TileEntityNote target, int instrument) {
            World world = target.getWorldObj();
            support = world.getBlock(target.xCoord, target.yCoord - 1, target.zCoord);
            metadata = world.getBlockMetadata(target.xCoord, target.yCoord - 1, target.zCoord);
            this.instrument = instrument;
        }

        boolean matches(TileEntityNote target) {
            World world = target.getWorldObj();
            return world.getBlock(target.xCoord, target.yCoord - 1, target.zCoord) == support
                && world.getBlockMetadata(target.xCoord, target.yCoord - 1, target.zCoord) == metadata;
        }
    }

    public static final class Events {

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void onPlay(NoteBlockEvent.Play event) {
            if (!(event.world instanceof WorldServer world) || OVERRIDES.isEmpty()
                || !world.blockExists(event.x, event.y, event.z)
                || !(world.getTileEntity(event.x, event.y, event.z) instanceof TileEntityNote target)) return;
            Tuning tuning = currentTuning(target);
            if (tuning == null || tuning.instrument == event.instrument.ordinal()) return;

            // WorldServer forwards the original event ID even if Forge's Play.instrument changed.
            // Replace that one action packet so vanilla clients hear the selected instrument once.
            event.setCanceled(true);
            world.func_73046_m()
                .getConfigurationManager()
                .sendToAllNear(
                    event.x,
                    event.y,
                    event.z,
                    64.0,
                    world.provider.dimensionId,
                    new S24PacketBlockAction(
                        event.x,
                        event.y,
                        event.z,
                        Blocks.noteblock,
                        tuning.instrument,
                        event.getVanillaNoteId()));
        }
    }
}
