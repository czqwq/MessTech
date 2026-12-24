/* SPDX-License-Identifier: MIT */

package li.cil.oc2.projector;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

import li.cil.ceres.api.Serialized;
import li.cil.oc2.MachineHost;
import li.cil.oc2.OC2;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.vm.MountContext;
import li.cil.sedna.device.virtio.VirtIOKeyboardDevice;
import li.cil.sedna.devicetree.DeviceTreeRegistry;
import li.cil.sedna.evdev.EvdevKeys;

/** RISC-V bus devices. Only the server thread owns the mount table and player sessions. */
public final class ProjectorDevices {

    private static final Map<DeviceTile, Keys> KEYBOARDS = new IdentityHashMap<>();
    private static final BitSet KEY_CODES = new BitSet();

    static {
        for (int code : EvdevKeys.ALL_KEYS) KEY_CODES.set(code);
    }

    private ProjectorDevices() {}

    public static void initialize() {
        DeviceTreeRegistry.putProvider(Framebuffer.class, new Framebuffer.Provider());
        ProjectorStreams.initialize();
    }

    public static void shutdown() {
        KEYBOARDS.clear();
        ProjectorStreams.shutdown();
    }

    public static void mount(MountContext context) throws IOException {
        if (context.z80()) return;
        for (DeviceTile tile : context.host()
            .peripherals()) {
            switch (tile.kind()) {
                case "keyboard" -> mountKeyboard(context, tile);
                case "projector" -> ProjectorStreams.mount(context, tile);
                default -> {}
            }
        }
    }

    private static void mountKeyboard(MountContext context, DeviceTile tile) throws IOException {
        if (KEYBOARDS.containsKey(tile)) throw new MountContext.Failure("device_does_not_fit");
        context.reserve(4096);
        context.identity("keyboard/" + tile.deviceId());
        VirtIOKeyboardDevice keyboard = new VirtIOKeyboardDevice(context.memory(), 8);
        context.add(-1, keyboard, keyboard.getInterrupt());
        context.state(keyboard);

        Keys keys = new Keys(context.host(), keyboard::trySendKeyEvent);
        context.state(keys);
        context.onTick(keys::flush);
        context.onClose(() -> KEYBOARDS.remove(tile, keys));
        KEYBOARDS.put(tile, keys);
    }

    public static boolean mounted(DeviceTile tile) {
        return KEYBOARDS.containsKey(tile) || ProjectorStreams.mounted(tile);
    }

    /** A bus scan can assign a new controller just before an old guest releases the keyboard. */
    public static boolean keyboardOf(DeviceTile keyboard, MachineHost target) {
        Keys keys = KEYBOARDS.get(keyboard);
        return keys != null && target != null
            && keys.host == target
            && keyboard.controller() == target
            && loaded(keyboard);
    }

    public static boolean supportsKey(int code) {
        return code > 0 && KEY_CODES.get(code);
    }

    /** Called by the validated container session. A player leaving range must still be allowed to release keys. */
    public static void key(DeviceTile tile, EntityPlayer player, int linuxKeyCode, boolean down) {
        Keys keys = KEYBOARDS.get(tile);
        if (keys == null || player == null || !supportsKey(linuxKeyCode)) return;
        if (down && (!keyboardOf(tile, keys.host) || player.worldObj != tile.getWorldObj()
            || !tile.canUse(player)
            || !OC2.canAccess(keys.host.owner(), player))) return;
        keys.event(player.getUniqueID(), linuxKeyCode, down);
    }

    static boolean loaded(DeviceTile tile) {
        World world = tile.getWorldObj();
        return world != null && !tile.isInvalid()
            && world.blockExists(tile.xCoord, tile.yCoord, tile.zCoord)
            && world.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile;
    }

    @FunctionalInterface
    interface KeySink {

        boolean send(int code, boolean down);
    }

    static final class Keys {

        private static final int CAPACITY = 256;
        private final MachineHost host;
        private final KeySink keyboard;
        private final Map<UUID, BitSet> users = new HashMap<>();
        private final BitSet target = new BitSet();
        // Signed evdev codes. Only events already accepted by VirtIO belong in the machine snapshot.
        private final ArrayDeque<Integer> pending = new ArrayDeque<>();
        @Serialized
        private final byte[] pressed = new byte[KEY_CODES.length()];
        private boolean reconcile = true;

        Keys(MachineHost host, KeySink keyboard) {
            this.host = host;
            this.keyboard = keyboard;
        }

        void flush() {
            while (!pending.isEmpty()) {
                int transition = pending.getFirst();
                if (!send(Math.abs(transition), transition > 0)) return;
                pending.removeFirst();
            }
            if (!reconcile) return;
            // A snapshot can outlive the sessions that held its modifiers. After prolonged congestion,
            // converge on the actual held keys rather than keeping an unbounded history of keystrokes.
            for (int state = 0; state <= 1; state++) {
                boolean down = state != 0;
                for (int code = 1; code < pressed.length; code++) {
                    if (target.get(code) == down && (pressed[code] != 0) != down && !send(code, down)) return;
                }
            }
            reconcile = false;
        }

        private boolean send(int code, boolean down) {
            if (!keyboard.send(code, down)) return false;
            pressed[code] = (byte) (down ? 1 : 0);
            return true;
        }

        void event(UUID player, int code, boolean down) {
            flush();
            if (down) {
                BitSet held = users.computeIfAbsent(player, ignored -> new BitSet());
                if (held.get(code)) return;
                held.set(code);
                if (target.get(code)) return;
            } else {
                BitSet held = users.get(player);
                if (held == null || !held.get(code)) return;
                held.clear(code);
                if (held.isEmpty()) users.remove(player);
                for (BitSet other : users.values()) {
                    if (other.get(code)) return;
                }
            }
            target.set(code, down);
            if (reconcile || pending.isEmpty() && send(code, down)) return;
            if (pending.size() < CAPACITY) pending.addLast(down ? code : -code);
            else reconcile = true;
        }
    }
}
