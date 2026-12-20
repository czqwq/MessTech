/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.vanilla;

import java.io.IOException;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntityComparator;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.MachineHost;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcMethod;

@IODeviceDescription(name = "CMPRTR")
public final class ComparatorDevice extends VanillaDevice<TileEntityComparator> {

    // See BlockRedstoneComparator.func_149969_d. The other bits hold rotation and power.
    private static final int SUBTRACT = 4;

    ComparatorDevice(MachineHost host, TileEntityComparator comparator, ForgeDirection side) {
        super(host, comparator, side);
    }

    @RpcMethod
    public int getOutputSignal() {
        return tile().getOutputSignal();
    }

    @RpcMethod
    public String getMode() {
        return (tile().getWorldObj()
            .getBlockMetadata(x, y, z) & SUBTRACT) == 0 ? "compare" : "subtract";
    }

    @RpcMethod(parameters = "mode")
    public void setMode(String mode) {
        if (!"compare".equals(mode) && !"subtract".equals(mode)) {
            throw new IllegalArgumentException("mode must be compare or subtract");
        }
        World world = tile().getWorldObj();
        Block block = world.getBlock(x, y, z);
        if (block != Blocks.powered_comparator && block != Blocks.unpowered_comparator) {
            throw new IllegalStateException("block has changed");
        }
        int metadata = world.getBlockMetadata(x, y, z);
        int updated = withMode(metadata, "subtract".equals(mode));
        if (updated == metadata) return;
        // A scheduled comparator update samples neighbouring inputs up to two blocks away.
        if (!world.checkChunksExist(x - 2, y, z - 2, x + 2, y, z + 2)) {
            throw new IllegalStateException("neighbouring chunk is not loaded");
        }
        if (!world.setBlockMetadataWithNotify(x, y, z, updated, 2)) {
            throw new IllegalStateException("could not update comparator");
        }
        world.scheduleBlockUpdate(x, y, z, block, 1);
    }

    static int withMode(int metadata, boolean subtract) {
        return subtract ? metadata | SUBTRACT : metadata & ~SUBTRACT;
    }

    @IOCallback(1)
    public void getOutputSignal(IOOutputStream out) throws IOException {
        out.writeU8(getOutputSignal());
    }

    @IOCallback(2)
    public void getMode(IOOutputStream out) throws IOException {
        out.writeU8("subtract".equals(getMode()) ? 1 : 0);
    }

    @IOCallback(3)
    public void setMode(IOInputStream in) throws IOException {
        int mode = in.readU8();
        if (mode > 1) throw new IllegalArgumentException("mode must be 0 or 1");
        setMode(mode == 0 ? "compare" : "subtract");
    }
}
