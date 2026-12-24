/* SPDX-License-Identifier: MIT */

package li.cil.oc2.serial;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;

import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.OC2;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.ethernet.NetworkDevices;
import li.cil.oc2.net.Packets;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.terminal.Terminal;
import li.cil.oc2.vm.MountContext;

/** Serial card mounting, side configuration and standalone terminal lifetime. Server thread only for live devices. */
public final class SerialDevices {

    public static final int GUI_ID = 42;
    private static final String CARD = "serial_interface_card";
    private static final String SIDE_TAG = "sides";
    private static final String ADDRESS_TAG = "address";
    private static final String TERMINAL_TAG = "oc2Serial";
    private static final int ALL_SIDES = 0x3F;

    private static final Map<MachineHost, Map<Integer, SerialCard>> CARDS = new WeakHashMap<>();
    private static final Map<DeviceTile, Screen> SCREENS = new WeakHashMap<>();

    private SerialDevices() {}

    private static SerialCard card(MachineHost host, int slot) {
        return CARDS.computeIfAbsent(host, ignored -> new HashMap<>())
            .computeIfAbsent(slot, ignored -> new SerialCard());
    }

    public static void addDevices(MachineHost host, List<RpcDevice> out) {
        if (host.robot()) return;
        IInventory inventory = host.hardware();
        for (int slot = 0; slot < inventory.getSizeInventory(); slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (isCard(stack)) {
                out.add(RpcDevice.forItem(host.machineId() + ":serial:" + slot, "serial", card(host, slot), stack));
            }
        }
    }

    public static void mount(MountContext context) throws IOException {
        MachineHost host = context.host();
        if (host.robot()) return;
        IInventory inventory = host.hardware();
        for (int slot = 0; slot < inventory.getSizeInventory(); slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (!isCard(stack)) continue;
            BufferedSerialDevice.initialize();
            card(host, slot).mount(context, slot, stack);
            host.changed();
        }
    }

    static boolean isCard(ItemStack stack) {
        return CARD.equals(Content.id(stack));
    }

    public static boolean use(ItemStack stack, EntityPlayer player) {
        if (!isCard(stack)) return false;
        if (!player.worldObj.isRemote && player.getCurrentEquippedItem() == stack && stack.stackSize == 1) {
            if (ensureAddress(stack) < 0) return true;
            player.inventory.markDirty();
            player.openGui(OC2.INSTANCE, GUI_ID, player.worldObj, player.inventory.currentItem, 0, 0);
        }
        return true;
    }

    public static String tooltip(ItemStack stack) {
        if (!isCard(stack)) return "";
        NBTTagCompound data = readCard(stack);
        if (!data.hasKey(ADDRESS_TAG, 3)) return StatCollector.translateToLocal("gui.oc2.serial_card.automatic");
        String text = StatCollector
            .translateToLocalFormatted("item.oc2.serial_interface_card.configuration", address(stack));
        if (sideMask(stack) != ALL_SIDES)
            text += "   " + StatCollector.translateToLocal("item.oc2.sided_device.is_configured");
        return text;
    }

    static int address(ItemStack stack) {
        return Math.max(0, Math.min(SerialFrame.MAX_ADDRESS, readCard(stack).getInteger(ADDRESS_TAG)));
    }

    static int ensureAddress(ItemStack stack) {
        NBTTagCompound tag = readCard(stack);
        if (!tag.hasKey(ADDRESS_TAG, 3) || tag.getInteger(ADDRESS_TAG) != address(stack)) {
            if (!setAddress(stack, SerialFrame.getRandomAddress())) return -1;
        }
        return address(stack);
    }

    static boolean setAddress(ItemStack stack, int address) {
        if (address < 0 || address > SerialFrame.MAX_ADDRESS) return false;
        NBTTagCompound tag = (NBTTagCompound) readCard(stack).copy();
        tag.setInteger(ADDRESS_TAG, address);
        return writeCard(stack, tag);
    }

    static int sideMask(ItemStack stack) {
        NBTTagCompound tag = readCard(stack);
        if (!tag.hasKey(SIDE_TAG, 7)) return ALL_SIDES;
        byte[] sides = tag.getByteArray(SIDE_TAG);
        if (sides.length != 6) return ALL_SIDES;
        int mask = 0;
        for (int i = 0; i < sides.length; i++) {
            if (sides[i] != 0) mask |= 1 << i;
        }
        return mask;
    }

    static boolean toggle(ItemStack stack, int side) {
        if (side < 0 || side >= 6) return false;
        NBTTagCompound tag = (NBTTagCompound) readCard(stack).copy();
        int mask = sideMask(stack) ^ (1 << side);
        if (mask == ALL_SIDES) {
            tag.removeTag(SIDE_TAG);
        } else {
            byte[] sides = new byte[6];
            for (int i = 0; i < 6; i++) sides[i] = (byte) ((mask >>> i) & 1);
            tag.setByteArray(SIDE_TAG, sides);
        }
        return writeCard(stack, tag);
    }

    private static NBTTagCompound readCard(ItemStack stack) {
        return stack != null && stack.hasTagCompound()
            && stack.getTagCompound()
                .hasKey("oc2", 10) ? stack.getTagCompound()
                    .getCompoundTag("oc2") : new NBTTagCompound();
    }

    private static boolean writeCard(ItemStack stack, NBTTagCompound data) {
        ItemStack updated = stack.copy();
        if (!updated.hasTagCompound()) updated.setTagCompound(new NBTTagCompound());
        updated.getTagCompound()
            .setTag("oc2", data);
        if (!Content.fitsPacket(updated)) return false;
        stack.setTagCompound(updated.getTagCompound());
        return true;
    }

    private static Screen screen(DeviceTile tile) {
        return SCREENS.computeIfAbsent(tile, ignored -> new Screen());
    }

    public static Terminal terminal(DeviceTile tile) {
        return screen(tile).terminal;
    }

    public static int address(DeviceTile tile) {
        return screen(tile).endpoint.address();
    }

    public static int baudRate(DeviceTile tile) {
        return screen(tile).endpoint.baudRate();
    }

    public static boolean connected(DeviceTile tile) {
        return tile.active();
    }

    public static void configure(DeviceTile tile, int address, int baudRate) {
        if (screen(tile).endpoint.configure(address, baudRate)) tile.markDirty();
    }

    public static void input(DeviceTile tile, byte[] bytes) {
        if (screen(tile).endpoint.input(bytes)) tile.markDirty();
    }

    public static void tick(DeviceTile tile) {
        if (!"terminal".equals(tile.kind()) || tile.getWorldObj().isRemote) return;
        Screen screen = screen(tile);
        SerialEndpoint endpoint = screen.endpoint;
        if (!screen.bound) {
            NetworkDevices.bind(
                tile,
                side -> side == tile.facing()
                    .getOpposite(),
                frame -> {
                    if (endpoint.receive(
                        tile.getWorldObj()
                            .getTotalWorldTime(),
                        frame)) tile.markDirty();
                });
            screen.bound = true;
            tile.markDirty();
        }
        long tick = tile.getWorldObj()
            .getTotalWorldTime();
        byte[] frame = endpoint.transmit(tick);
        if (frame != null) {
            NetworkDevices.transmit(tile, frame);
            tile.markDirty();
        }
        boolean connected = NetworkDevices.connected(tile);
        if (connected != tile.active()) tile.setActive(connected);
        byte[] bytes = endpoint.output();
        if (bytes.length == 0) return;
        screen.terminal.put(bytes);
        endpoint.input(screen.terminal.drainInput());
        if (endpoint.frameError() && tick - tile.data()
            .getLong("oc2FrameError") > 2) {
            tile.data()
                .setLong("oc2FrameError", tick);
            tile.sync();
        }
        tile.markDirty();
        Packets.output(tile, bytes);
    }

    public static void unload(DeviceTile tile) {
        Screen screen = SCREENS.get(tile);
        if (screen != null && screen.bound) {
            NetworkDevices.unbind(tile);
            screen.bound = false;
        }
        // Forge can save after onChunkUnload. The weak entry retains the state through that last write.
    }

    public static void write(DeviceTile tile, NBTTagCompound tag) {
        if (!"terminal".equals(tile.kind())) return;
        Screen screen = screen(tile);
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger(ADDRESS_TAG, screen.endpoint.address());
        data.setInteger("baudRate", screen.endpoint.baudRate());
        data.setByteArray("input", screen.endpoint.pendingInput());
        data.setByteArray("output", screen.endpoint.pendingOutput());
        screen.terminal.write(data);
        tag.setTag(TERMINAL_TAG, data);
    }

    public static void read(DeviceTile tile, NBTTagCompound tag) {
        // During chunk loading the block and the World reference can still be unavailable.
        if (!tag.hasKey(TERMINAL_TAG, 10)) return;
        unload(tile);
        Screen screen = new Screen();
        NBTTagCompound data = tag.getCompoundTag(TERMINAL_TAG);
        screen.endpoint.configure(data.getInteger(ADDRESS_TAG), data.getInteger("baudRate"));
        screen.endpoint.restore(
            data.hasKey("input", 7) ? data.getByteArray("input") : new byte[0],
            data.hasKey("output", 7) ? data.getByteArray("output") : new byte[0]);
        screen.terminal.read(data);
        SCREENS.put(tile, screen);
    }

    private static final class Screen {

        final Terminal terminal = new Terminal();
        final SerialEndpoint endpoint = new SerialEndpoint();
        boolean bound;
    }
}
