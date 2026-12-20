/* SPDX-License-Identifier: MIT */

package li.cil.oc2.projector;

import java.io.IOException;
import java.util.BitSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

import li.cil.ceres.api.Serialized;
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

        Keys keys = new Keys(keyboard);
        context.state(keys);
        context.onTick(keys::resume);
        context.onClose(() -> KEYBOARDS.remove(tile, keys));
        KEYBOARDS.put(tile, keys);
    }

    public static boolean mounted(DeviceTile tile) {
        return KEYBOARDS.containsKey(tile) || ProjectorStreams.mounted(tile);
    }

    /** Called by the validated container session. A player leaving range must still be allowed to release keys. */
    public static void key(DeviceTile tile, EntityPlayer player, int linuxKeyCode, boolean down) {
        Keys keys = KEYBOARDS.get(tile);
        if (keys == null || player == null || linuxKeyCode < 0 || !KEY_CODES.get(linuxKeyCode)) return;
        if (down && (!loaded(tile) || player.worldObj != tile.getWorldObj() || !tile.canUse(player))) return;
        keys.event(player.getUniqueID(), linuxKeyCode, down);
    }

    static boolean loaded(DeviceTile tile) {
        World world = tile.getWorldObj();
        return world != null && !tile.isInvalid()
            && world.blockExists(tile.xCoord, tile.yCoord, tile.zCoord)
            && world.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile;
    }

    private static final class Keys {

        private final VirtIOKeyboardDevice keyboard;
        private final Map<UUID, BitSet> users = new HashMap<>();
        @Serialized
        private final byte[] pressed = new byte[KEY_CODES.length()];
        private boolean resumed;

        private Keys(VirtIOKeyboardDevice keyboard) {
            this.keyboard = keyboard;
        }

        // A snapshot can outlive the GUI session whose modifier keys were held at save time.
        private void resume() {
            if (resumed) return;
            resumed = true;
            for (int code = 0; code < pressed.length; code++) {
                if (pressed[code] != 0) {
                    keyboard.sendKeyEvent(code, false);
                    pressed[code] = 0;
                }
            }
        }

        private void event(UUID player, int code, boolean down) {
            resume();
            if (down) {
                BitSet held = users.computeIfAbsent(player, ignored -> new BitSet());
                if (held.get(code)) return;
                held.set(code);
                if (pressed[code] == 0) {
                    pressed[code] = 1;
                    keyboard.sendKeyEvent(code, true);
                }
            } else {
                BitSet held = users.get(player);
                if (held == null || !held.get(code)) return;
                held.clear(code);
                if (held.isEmpty()) users.remove(player);
                for (BitSet other : users.values()) {
                    if (other.get(code)) return;
                }
                pressed[code] = 0;
                keyboard.sendKeyEvent(code, false);
            }
        }
    }
}
