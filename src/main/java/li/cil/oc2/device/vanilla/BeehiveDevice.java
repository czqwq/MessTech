/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.vanilla;

import java.io.IOException;

import net.minecraftforge.common.util.ForgeDirection;

import ganymedes01.etfuturum.tileentities.TileEntityBeeHive;
import li.cil.oc2.MachineHost;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcMethod;

@IODeviceDescription(name = "BHIVE")
public final class BeehiveDevice extends VanillaDevice<TileEntityBeeHive> {

    BeehiveDevice(MachineHost host, TileEntityBeeHive hive, ForgeDirection side) {
        super(host, hive, side);
    }

    @RpcMethod
    public int getHoneyLevel() {
        return tile().getHoneyLevel();
    }

    @RpcMethod
    public int getBeeCount() {
        return tile().getBeeCount();
    }

    @RpcMethod
    public boolean isSedated() {
        return tile().isSmoked();
    }

    @IOCallback(1)
    public void getHoneyLevel(IOOutputStream out) throws IOException {
        out.writeU8(getHoneyLevel());
    }

    @IOCallback(2)
    public void getBeeCount(IOOutputStream out) throws IOException {
        out.writeU8(getBeeCount());
    }

    @IOCallback(3)
    public void isSedated(IOOutputStream out) throws IOException {
        out.writeU8(isSedated() ? 1 : 0);
    }
}
