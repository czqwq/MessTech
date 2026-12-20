/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.vanilla;

import java.io.IOException;
import java.util.function.IntSupplier;

import net.minecraft.tileentity.TileEntityBrewingStand;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.MachineHost;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcMethod;

@IODeviceDescription(name = "BREW")
public final class BrewingStandDevice extends VanillaDevice<TileEntityBrewingStand> {

    private final IntSupplier fuel;

    BrewingStandDevice(MachineHost host, TileEntityBrewingStand stand, ForgeDirection side, IntSupplier fuel) {
        super(host, stand, side);
        this.fuel = fuel;
    }

    @RpcMethod
    public int getBrewTime() {
        return tile().getBrewTime();
    }

    @RpcMethod(description = "Remaining brewing fuel. Vanilla Minecraft 1.7.10 stands require none and report zero.")
    public int getFuel() {
        tile();
        return Math.max(0, fuel.getAsInt());
    }

    @IOCallback(1)
    public void getBrewTime(IOOutputStream out) throws IOException {
        out.writeU16(getBrewTime());
    }

    @IOCallback(2)
    public void getFuel(IOOutputStream out) throws IOException {
        out.writeU8(Math.min(255, getFuel()));
    }
}
