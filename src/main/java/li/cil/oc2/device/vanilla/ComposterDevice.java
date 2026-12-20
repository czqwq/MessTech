/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.vanilla;

import java.io.IOException;

import net.minecraft.block.Block;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.MachineHost;
import li.cil.oc2.device.world.WorldDevices;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcMethod;

@IODeviceDescription(name = "CMPSTR")
public final class ComposterDevice {

    private final MachineHost host;
    private final World world;
    private final int x;
    private final int y;
    private final int z;
    private final ForgeDirection side;
    private final Block target;

    ComposterDevice(MachineHost host, int x, int y, int z, ForgeDirection side, Block target) {
        this.host = host;
        this.world = host.world();
        this.x = x;
        this.y = y;
        this.z = z;
        this.side = side;
        this.target = target;
    }

    @RpcMethod
    public int getLevel() {
        if (!isCurrent()) throw new IllegalStateException("block has changed");
        if (!WorldDevices.canAccess(host, x, y, z, side)) throw new IllegalStateException("not allowed");
        if (!isCurrent()) throw new IllegalStateException("block has changed");
        // BlockComposter stores level directly in metadata, 7 while maturing and 8 when harvestable.
        return world.getBlockMetadata(x, y, z);
    }

    private boolean isCurrent() {
        return world instanceof WorldServer && host.world() == world
            && world.blockExists(x, y, z)
            && world.getBlock(x, y, z) == target;
    }

    @IOCallback(1)
    public void getLevel(IOOutputStream out) throws IOException {
        out.writeU8(getLevel());
    }
}
