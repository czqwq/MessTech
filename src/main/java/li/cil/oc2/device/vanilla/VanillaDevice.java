/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.vanilla;

import java.io.IOException;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.MachineHost;
import li.cil.oc2.device.world.WorldDevices;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IOOutputStream;

/** An address must never acquire access to a different block between bus scans. */
abstract class VanillaDevice<T extends TileEntity> {

    private final MachineHost host;
    private final T target;
    private final ForgeDirection side;
    final int x;
    final int y;
    final int z;

    VanillaDevice(MachineHost host, T target, ForgeDirection side) {
        this.host = host;
        this.target = target;
        this.side = side;
        x = target.xCoord;
        y = target.yCoord;
        z = target.zCoord;
    }

    final T tile() {
        World world = host.world();
        if (!isCurrent(world)) throw new IllegalStateException("block has changed");
        if (!WorldDevices.canAccess(host, x, y, z, side)) throw new IllegalStateException("not allowed");
        // Forge protection handlers invoked above may have removed the target.
        if (!isCurrent(world)) throw new IllegalStateException("block has changed");
        return target;
    }

    private boolean isCurrent(World world) {
        return world instanceof WorldServer && target.getWorldObj() == world
            && !target.isInvalid()
            && world.blockExists(x, y, z)
            && world.getTileEntity(x, y, z) == target;
    }

    final void markChanged(T target) {
        World world = target.getWorldObj();
        // TileEntity.markDirty() also probes neighbours up to two blocks away in 1.7.10.
        if (world.checkChunksExist(x - 2, y, z - 2, x + 2, y, z + 2)) {
            target.markDirty();
        } else {
            world.markTileEntityChunkModified(x, y, z, target);
        }
        world.markBlockForUpdate(x, y, z);
    }

    static void writeText(IOOutputStream out, String text) throws IOException {
        if (text == null) return;
        for (int i = 0; i < Math.min(IOCallback.MAX_DATA_SIZE, text.length()); i++) {
            char c = text.charAt(i);
            out.writeU8(c >= ' ' && c <= '~' ? c : '?');
        }
    }
}
