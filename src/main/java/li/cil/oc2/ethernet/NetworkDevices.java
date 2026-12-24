/* SPDX-License-Identifier: MIT */

package li.cil.oc2.ethernet;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.OC2;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.integration.computercraft.ComputerCraft;
import li.cil.oc2.integration.oc.OCEnvironment;
import li.cil.oc2.vm.MountContext;
import li.cil.sedna.device.virtio.VirtIONetworkDevice;

/**
 * OC2 VirtIO NICs and paired tunnel endpoints. The server thread owns the network. A VM receives
 * packets only from its own onTick callback, while that VM's worker has yielded.
 */
public final class NetworkDevices {

    public static final int GUI_ID = 38;
    public static final int MAX_CABLE_DISTANCE = NetworkCable.MAX_DISTANCE;
    public static final int CABLE_RENDER_DISTANCE = 100;
    static final String NIC = "network_interface_card";
    private static final String TUNNEL = "oc2:tunnel";
    private static final String SIDES = "oc2:nicSides";
    private static final int ALL_SIDES = 0x3f;
    private static final int MAX_INBOX_BYTES = 32 * 1024;
    private static final int TUNNEL_BYTES_PER_TICK = 32 * 1024 / 20;
    private static final int VIRTIO_QUEUE_SIZE = 64;

    private static final Map<UUID, Set<Inbox>> TUNNELS = new HashMap<>();

    private NetworkDevices() {}

    public static void mount(MountContext context) throws IOException {
        if (context.z80()) return;
        IInventory inventory = context.host()
            .hardware();
        for (int slot = 0; slot < inventory.getSizeInventory(); slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            String id = Content.id(stack);
            boolean wired = NIC.equals(id);
            if (!wired && !isTunnel(stack)) continue;

            VirtIONetworkDevice nic = new VirtIONetworkDevice(context.memory(), VIRTIO_QUEUE_SIZE);
            context.add(slot, nic, nic.getInterrupt());
            context.state(nic);
            int sides = sides(stack);
            UUID tunnel = tunnelId(stack);
            context.identity(id + "/" + (wired ? Integer.toString(sides) : String.valueOf(tunnel)));
            Consumer<byte[]> send;
            if (wired) {
                send = attach(context, side -> (sides & side.flag) != 0, nic::writeEthernetFrame, true);
            } else {
                send = attachTunnel(context, tunnel, nic::writeEthernetFrame);
            }
            int budget = wired ? Ethernet.CABLE_BYTES_PER_TICK : TUNNEL_BYTES_PER_TICK;
            context.onTick(() -> pump(nic, send, budget));
        }
    }

    private static void pump(VirtIONetworkDevice nic, Consumer<byte[]> send, int budget) {
        byte[] frame;
        while (budget > 0 && (frame = nic.readEthernetFrame()) != null) {
            budget -= Ethernet.cost(frame);
            if (Ethernet.valid(frame)) send.accept(frame);
        }
    }

    /** A serial card shares wired links but is not itself an OC modem or an Ethernet tunnel. */
    public static Consumer<byte[]> attach(MountContext context, Predicate<ForgeDirection> localSides,
        Consumer<byte[]> receive) {
        return attach(context, localSides, receive, false);
    }

    private static Consumer<byte[]> attach(MountContext context, Predicate<ForgeDirection> localSides,
        Consumer<byte[]> receive, boolean nic) {
        MachineHost host = context.host();
        if (!(host instanceof DeviceTile tile)) return ignored -> {};
        Inbox inbox = new Inbox(context, receive);
        Ethernet.Port port = new Ethernet.Port(
            side -> localSides.test(Ethernet.toLocal(side, host.facing())),
            inbox::offer,
            nic);
        Ethernet.bind(tile, port);
        context.onClose(() -> Ethernet.remove(tile, port));
        return frame -> {
            if (!Ethernet.valid(frame)) return;
            Ethernet.transmit(tile, port, frame);
            if (nic && Config.allowOCFrames && host instanceof OCEnvironment bridge) {
                bridge.onOCFrame(frame);
            }
        };
    }

    private static Consumer<byte[]> attachTunnel(MountContext context, UUID id, Consumer<byte[]> receiver) {
        if (id == null) return ignored -> {};
        Inbox inbox = new Inbox(context, receiver);
        Set<Inbox> peers = TUNNELS.computeIfAbsent(id, ignored -> new HashSet<>());
        peers.add(inbox);
        context.onClose(() -> {
            peers.remove(inbox);
            if (peers.isEmpty()) TUNNELS.remove(id, peers);
        });
        return frame -> {
            for (Inbox peer : peers) {
                if (peer != inbox) peer.offer(frame);
            }
        };
    }

    /** Native modem traffic terminates at the NIC. It is never reflected straight back onto the wire. */
    public static boolean receiveOCFrame(MachineHost host, byte[] frame) {
        return Config.allowOCFrames && host instanceof DeviceTile tile
            && Ethernet.valid(frame)
            && Ethernet.receiveOCFrame(tile, frame.clone());
    }

    /** Register a terminal or gateway on its world-facing sides. Re-registering refreshes the callback. */
    public static void bind(DeviceTile tile, Predicate<ForgeDirection> globalSides, Consumer<byte[]> receive) {
        if (tile.getWorldObj() == null || tile.getWorldObj().isRemote
            || tile.isInvalid()
            || tile instanceof MachineHost) {
            return;
        }
        unbind(tile);
        Ethernet.bind(tile, new Ethernet.Port(globalSides, receive, false));
    }

    public static void unbind(DeviceTile tile) {
        if (!(tile instanceof MachineHost)) Ethernet.remove(tile, null);
    }

    public static boolean transmit(DeviceTile tile, byte[] frame) {
        return Ethernet.valid(frame) && Ethernet.transmit(tile, null, frame);
    }

    public static boolean connected(DeviceTile tile) {
        return Ethernet.connected(tile);
    }

    public static void tick(DeviceTile tile) {
        ComputerCraft.tick(tile);
        NetworkCable.tick(tile);
    }

    public static void unload(DeviceTile tile) {
        ComputerCraft.unload(tile);
    }

    public static void broken(DeviceTile tile) {
        NetworkCable.disconnect(tile);
    }

    public static boolean activate(DeviceTile tile, EntityPlayer player) {
        return NetworkCable.activate(tile, player);
    }

    public static List<ChunkCoordinates> connections(DeviceTile tile) {
        return NetworkCable.connections(tile);
    }

    public static void shutdown() {
        ComputerCraft.shutdown();
        TUNNELS.clear();
        Ethernet.clear();
    }

    public static boolean use(ItemStack stack, EntityPlayer player) {
        String id = Content.id(stack);
        if (NIC.equals(id) || isTunnel(stack)) {
            if (!player.worldObj.isRemote && player.getCurrentEquippedItem() == stack && stack.stackSize == 1) {
                player.openGui(OC2.INSTANCE, GUI_ID, player.worldObj, player.inventory.currentItem, 0, 0);
            }
            return true;
        }
        if ("network_cable".equals(id) && player.isSneaking()) {
            if (!player.worldObj.isRemote) NetworkCable.clearSelection(player);
            return true;
        }
        return false;
    }

    public static String tooltip(ItemStack stack) {
        if (NIC.equals(Content.id(stack)) && sides(stack) != ALL_SIDES) {
            return StatCollector.translateToLocal("item.oc2.sided_device.is_configured");
        }
        if (isTunnel(stack)) {
            UUID id = tunnelId(stack);
            if (id != null) {
                return StatCollector.translateToLocalFormatted(
                    "tooltip.oc2.network_tunnel_id",
                    id.toString()
                        .substring(0, 8) + "...");
            }
        }
        return "";
    }

    public static boolean isTunnel(ItemStack stack) {
        String id = Content.id(stack);
        return "network_tunnel_card".equals(id) || "network_tunnel_module".equals(id);
    }

    public static UUID tunnelId(ItemStack stack) {
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        if (tag == null || !tag.hasKey(TUNNEL, 8)) return null;
        String value = tag.getString(TUNNEL);
        if (value.length() != 36) return null;
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    static boolean link(ItemStack a, ItemStack b) {
        String id = UUID.randomUUID()
            .toString();
        ItemStack first = a.copy();
        ItemStack second = b.copy();
        tag(first).setString(TUNNEL, id);
        tag(second).setString(TUNNEL, id);
        if (!Content.fitsPacket(first) || !Content.fitsPacket(second)) return false;
        a.setTagCompound(first.getTagCompound());
        b.setTagCompound(second.getTagCompound());
        return true;
    }

    public static int sides(ItemStack stack) {
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        return tag != null && tag.hasKey(SIDES, 1) ? tag.getByte(SIDES) & ALL_SIDES : ALL_SIDES;
    }

    static boolean toggle(ItemStack stack, int side) {
        int mask = sides(stack) ^ (1 << side);
        ItemStack candidate = stack.copy();
        NBTTagCompound tag = tag(candidate);
        if (mask == ALL_SIDES) {
            tag.removeTag(SIDES);
            if (tag.hasNoTags()) candidate.setTagCompound(null);
        } else {
            tag.setByte(SIDES, (byte) mask);
        }
        if (!Content.fitsPacket(candidate)) return false;
        stack.setTagCompound(candidate.getTagCompound());
        return true;
    }

    private static NBTTagCompound tag(ItemStack stack) {
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        return stack.getTagCompound();
    }

    /** The server alone fills and drains this queue. The guest side has its own Sedna queues. */
    private static final class Inbox {

        private final ArrayDeque<byte[]> frames = new ArrayDeque<>();
        private int size;

        private Inbox(MountContext context, Consumer<byte[]> receive) {
            context.onTick(() -> {
                int count = frames.size();
                while (count-- > 0) {
                    byte[] frame = frames.removeFirst();
                    size -= frame.length;
                    receive.accept(frame);
                }
            });
        }

        private void offer(byte[] frame) {
            if (size + frame.length > MAX_INBOX_BYTES) return;
            frames.addLast(frame);
            size += frame.length;
        }
    }
}
