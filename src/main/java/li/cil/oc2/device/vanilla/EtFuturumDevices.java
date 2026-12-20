/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.vanilla;

import java.util.List;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import ganymedes01.etfuturum.blocks.BlockComposter;
import ganymedes01.etfuturum.tileentities.TileEntityBeeHive;
import ganymedes01.etfuturum.tileentities.TileEntityBlastFurnace;
import ganymedes01.etfuturum.tileentities.TileEntityNewBeacon;
import ganymedes01.etfuturum.tileentities.TileEntityNewBrewingStand;
import ganymedes01.etfuturum.tileentities.TileEntitySmoker;
import ganymedes01.etfuturum.tileentities.TileEntityWoodSign;
import li.cil.oc2.MachineHost;
import li.cil.oc2.rpc.RpcDevice;

/** Loaded only when Et Futurum provides the corresponding modern vanilla blocks. */
final class EtFuturumDevices {

    private EtFuturumDevices() {}

    static boolean attach(MachineHost host, int x, int y, int z, ForgeDirection side, Block block, TileEntity tile,
        UUID id, String[] aliases, List<RpcDevice> out) {
        if (block instanceof BlockComposter) {
            // Et Futurum supplies a transient hopper inventory here, with no persistent tile.
            out.add(new RpcDevice(id, "composter", new ComposterDevice(host, x, y, z, side, block), aliases));
        } else if (tile instanceof TileEntityBeeHive hive) {
            out.add(new RpcDevice(id, "beehive", new BeehiveDevice(host, hive, side), aliases));
        } else if (tile instanceof TileEntityNewBeacon beacon) {
            out.add(new RpcDevice(id, "beacon", new BeaconDevice(host, beacon, side), aliases));
        } else if (tile instanceof TileEntityWoodSign sign) {
            out.add(new RpcDevice(id, "sign", new SignDevice(host, sign, side), aliases));
        } else if (tile instanceof TileEntityNewBrewingStand stand) {
            out.add(
                new RpcDevice(id, "brewing_stand", new BrewingStandDevice(host, stand, side, stand::getFuel), aliases));
        } else if (tile instanceof TileEntityBlastFurnace furnace) {
            // Both Et Futurum furnaces finish a recipe at 100 ticks in updateEntity.
            out.add(
                new RpcDevice(
                    id,
                    "furnace",
                    new FurnaceDevice<>(
                        host,
                        furnace,
                        side,
                        t -> t.furnaceBurnTime,
                        t -> t.currentItemBurnTime,
                        t -> t.furnaceCookTime,
                        100),
                    aliases));
        } else if (tile instanceof TileEntitySmoker smoker) {
            out.add(
                new RpcDevice(
                    id,
                    "furnace",
                    new FurnaceDevice<>(
                        host,
                        smoker,
                        side,
                        t -> t.furnaceBurnTime,
                        t -> t.currentItemBurnTime,
                        t -> t.furnaceCookTime,
                        100),
                    aliases));
        } else {
            return false;
        }
        return true;
    }
}
