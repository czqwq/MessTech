/* SPDX-License-Identifier: MIT */

package li.cil.oc2.sound;

import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.world.World;

import li.cil.oc2.MachineHost;
import li.cil.oc2.block.DeviceTile;

/** Server-thread drive sounds. Cooldowns are kept separately for spin, loading and ejecting. */
public final class MachineSounds {

    private static final Map<Object, long[]> LAST_SOUND = new WeakHashMap<>();

    private MachineSounds() {}

    static void clear() {
        LAST_SOUND.clear();
    }

    public static void media(DeviceTile drive, boolean inserted) {
        World world = drive.getWorldObj();
        if (world == null || world.isRemote || !ready(drive, inserted ? 1 : 2, 100)) return;
        String medium = "flash_drive".equals(drive.kind()) ? "flash" : "floppy";
        emit(world, drive.xCoord, drive.yCoord, drive.zCoord, medium + (inserted ? "_insert" : "_eject"));
    }

    public static void access(MachineHost host, DeviceTile drive, boolean floppy) {
        World world = host.world();
        if (world == null || world.isRemote || !ready(drive == null ? host : drive, floppy ? 3 : 0, 1000)) return;
        if (drive == null) {
            emit(world, host.x(), host.y(), host.z(), floppy ? "floppy_access" : "hdd_access");
        } else if (drive.getWorldObj() == world && !drive.isInvalid() && floppy) {
            emit(world, drive.xCoord, drive.yCoord, drive.zCoord, "floppy_access");
        }
    }

    private static boolean ready(Object source, int index, int cooldownMillis) {
        long[] last = LAST_SOUND.computeIfAbsent(source, ignored -> new long[4]);
        long now = System.nanoTime();
        if (last[index] != 0 && now - last[index] < cooldownMillis * 1_000_000L) return false;
        last[index] = now;
        return true;
    }

    private static void emit(World world, int x, int y, int z, String sound) {
        world.playSoundEffect(
            x + 0.5,
            y + 0.5,
            z + 0.5,
            "oc2:" + sound,
            0.925f + world.rand.nextFloat() * 0.05f,
            0.85f + world.rand.nextFloat() * 0.1f);
    }
}
