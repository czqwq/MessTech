/* SPDX-License-Identifier: MIT */

package li.cil.oc2.sound;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.world.World;
import net.minecraftforge.common.util.FakePlayer;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.rpc.RpcMethod;
import li.cil.oc2.vm.MountContext;
import li.cil.sedna.device.virtio.VirtIOSoundDevice;

/** RISC-V VirtIO sound cards, with an optional higher-level path for Lua programs. */
public final class SoundCards {

    public static final int AUDIBLE_DISTANCE = 32;
    private static final int SENDS_PER_TICK = 4;
    private static final Map<MachineHost, Map<Integer, Card>> MOUNTED = new IdentityHashMap<>();
    private static final List<Card> STREAMS = new ArrayList<>();
    private static final SoundBudget BUDGET = new SoundBudget();
    private static SimpleNetworkWrapper channel;
    private static int nextId;
    private static int firstStream;

    private SoundCards() {}

    public static void initialize() {
        if (channel != null) return;
        channel = NetworkRegistry.INSTANCE.newSimpleChannel("oc2:sound");
        channel.registerMessage(SoundMessage.class, SoundMessage.class, 0, Side.CLIENT);
        FMLCommonHandler.instance()
            .bus()
            .register(new SoundCards());
    }

    public static void shutdown() {
        STREAMS.clear();
        MOUNTED.clear();
        firstStream = 0;
        BUDGET.update(0, 0);
        MachineSounds.clear();
    }

    public static void mount(MountContext context) throws IOException {
        if (context.z80()) return;
        MachineHost host = context.host();
        IInventory inventory = host.hardware();
        for (int slot = 0; slot < inventory.getSizeInventory(); slot++) {
            if (!"sound_card".equals(Content.id(inventory.getStackInSlot(slot)))) continue;
            context.reserve(SoundStream.MAX_SAMPLES + 2 * 65536);
            Card card = new Card(host, slot);
            VirtIOSoundDevice device = new VirtIOSoundDevice(context.memory(), card.stream, context.clock());
            context.add(slot, device, device.getInterrupt());
            context.state(device);
            context.onClose(card::remove);
            MOUNTED.computeIfAbsent(host, ignored -> new HashMap<>())
                .put(slot, card);
            STREAMS.add(card);
        }
    }

    public static void addDevices(MachineHost host, List<RpcDevice> out) {
        IInventory inventory = host.hardware();
        if ("cpu_z80".equals(Content.id(inventory.getStackInSlot(0)))) return;
        for (int slot = 0; slot < inventory.getSizeInventory(); slot++) {
            if ("sound_card".equals(Content.id(inventory.getStackInSlot(slot)))) {
                out.add(new RpcDevice(host.machineId() + ":sound:" + slot, "sound_card", new Controls(host, slot)));
            }
        }
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || STREAMS.isEmpty()) return;
        BUDGET.update(Config.soundCardAverageMaxBytesPerSecond, System.nanoTime());
        int remaining = SENDS_PER_TICK;
        int count = STREAMS.size();
        int start = firstStream;
        for (int attempt = 0; attempt < count && remaining > 0; attempt++) {
            int index = (start + attempt) % count;
            Card card = STREAMS.get(index);
            SoundStream.Frame frame = card.stream.poll();
            if (frame != null && card.send(frame)) {
                // Continue after the last successful stream even if this tick exhausted the global byte budget.
                firstStream = index + 1;
                remaining--;
            }
        }
    }

    private static final class Card {

        private final MachineHost host;
        private final int slot;
        private final int id = ++nextId;
        private final SoundStream stream = new SoundStream();
        private int firstPlayer;
        private boolean sent;

        Card(MachineHost host, int slot) {
            this.host = host;
            this.slot = slot;
        }

        boolean send(SoundStream.Frame frame) {
            World world = host.world();
            if (world == null || world.isRemote || channel == null) return false;
            List<?> players = world.playerEntities;
            int count = players.size();
            SoundMessage message = null;
            for (int i = 0; i < count; i++) {
                int index = (i + firstPlayer) % count;
                Object entity = players.get(index);
                if (!(entity instanceof EntityPlayerMP player) || player instanceof FakePlayer
                    || player.isDead
                    || player.playerNetServerHandler == null
                    || player.worldObj != world
                    || player.getDistanceSq(host.x() + 0.5, host.y() + 0.5, host.z() + 0.5)
                        > AUDIBLE_DISTANCE * AUDIBLE_DISTANCE)
                    continue;
                if (!BUDGET.take(SoundMessage.HEADER_BYTES + frame.data.length)) {
                    // Under contention the next frame starts with the first listener skipped this time.
                    firstPlayer = index;
                    break;
                }
                if (message == null) message = new SoundMessage(host, id, frame);
                channel.sendTo(message, player);
            }
            if (message != null) sent = frame != SoundStream.Frame.STOP;
            return message != null;
        }

        void remove() {
            STREAMS.remove(this);
            Map<Integer, Card> cards = MOUNTED.get(host);
            if (cards != null) {
                cards.remove(slot, this);
                if (cards.isEmpty()) MOUNTED.remove(host);
            }
            if (sent) send(SoundStream.Frame.STOP);
        }
    }

    /** The RPC bus may be rescanned during a boot. Resolve the live card by its slot on each call. */
    public static final class Controls {

        private final MachineHost host;
        private final int slot;

        private Controls(MachineHost host, int slot) {
            this.host = host;
            this.slot = slot;
        }

        private SoundStream stream() {
            Map<Integer, Card> cards = MOUNTED.get(host);
            Card card = cards == null ? null : cards.get(slot);
            if (card == null) throw new IllegalStateException("Sound card is not mounted");
            return card.stream;
        }

        @RpcMethod(
            parameters = { "frequency", "duration" },
            description = "Play a tone in Hz for a duration in milliseconds.")
        public boolean beep(int frequency, int duration) {
            return stream().beep(frequency, duration);
        }

        @RpcMethod(parameters = { "samples", "sampleRate" }, description = "Queue mono G.711 mu-law samples.")
        public boolean play(byte[] samples, int sampleRate) {
            return stream().play(samples, sampleRate);
        }

        @RpcMethod
        public void stop() {
            stream().stop();
        }
    }
}
