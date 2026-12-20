/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.vanilla;

import java.io.IOException;
import java.util.function.ToIntFunction;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.MachineHost;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcMethod;

@IODeviceDescription(name = "FRNACE")
public final class FurnaceDevice<T extends TileEntity> extends VanillaDevice<T> {

    private final ToIntFunction<T> remaining;
    private final ToIntFunction<T> duration;
    private final ToIntFunction<T> progress;
    private final int cookTicks;

    static FurnaceDevice<TileEntityFurnace> vanilla(MachineHost host, TileEntityFurnace furnace, ForgeDirection side) {
        // TileEntityFurnace.updateEntity uses a fixed cooking time for every recipe.
        return new FurnaceDevice<>(
            host,
            furnace,
            side,
            t -> t.furnaceBurnTime,
            t -> t.currentItemBurnTime,
            t -> t.furnaceCookTime,
            200);
    }

    FurnaceDevice(MachineHost host, T furnace, ForgeDirection side, ToIntFunction<T> remaining,
        ToIntFunction<T> duration, ToIntFunction<T> progress, int cookTicks) {
        super(host, furnace, side);
        this.remaining = remaining;
        this.duration = duration;
        this.progress = progress;
        this.cookTicks = cookTicks;
    }

    @RpcMethod
    public int getBurnTime() {
        return Math.max(0, remaining.applyAsInt(tile()));
    }

    @RpcMethod
    public int getBurnDuration() {
        return Math.max(0, duration.applyAsInt(tile()));
    }

    @RpcMethod(description = "OC1 furnace alias for getBurnDuration.")
    public int getCurrentItemBurnTime() {
        return getBurnDuration();
    }

    @RpcMethod
    public int getCookTime() {
        return Math.max(0, progress.applyAsInt(tile()));
    }

    @RpcMethod
    public int getCookTimeTotal() {
        tile();
        return cookTicks;
    }

    @RpcMethod
    public boolean isBurning() {
        return getBurnTime() > 0;
    }

    @IOCallback(1)
    public void getBurnTime(IOOutputStream out) throws IOException {
        out.writeU16(Math.min(getBurnTime(), 0xFFFF));
    }

    @IOCallback(2)
    public void getBurnDuration(IOOutputStream out) throws IOException {
        out.writeU16(Math.min(getBurnDuration(), 0xFFFF));
    }

    @IOCallback(3)
    public void getCookTime(IOOutputStream out) throws IOException {
        out.writeU16(Math.min(getCookTime(), 0xFFFF));
    }

    @IOCallback(4)
    public void getCookTimeTotal(IOOutputStream out) throws IOException {
        out.writeU16(getCookTimeTotal());
    }

    @IOCallback(5)
    public void isBurning(IOOutputStream out) throws IOException {
        out.writeU8(isBurning() ? 1 : 0);
    }
}
