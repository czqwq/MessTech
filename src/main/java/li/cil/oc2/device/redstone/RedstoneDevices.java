/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.redstone;

import java.util.List;
import java.util.function.IntPredicate;

import net.minecraft.block.Block;
import net.minecraft.inventory.IInventory;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.rpc.RpcSide;

/** Forge-side wiring for the OC2 redstone interface and the cards installed in a computer. */
public final class RedstoneDevices {

    private static final String BLOCK = "redstone_interface";
    private static final String CARD = "redstone_interface_card";
    private static final String OUTPUT = "redstoneOutput";
    private static final int FIRST_CARD = 10;
    private static final int CARD_END = 14;

    private RedstoneDevices() {}

    public static boolean provides(String kind) {
        return "computer".equals(kind) || BLOCK.equals(kind);
    }

    public static void addDevices(MachineHost host, List<RpcDevice> out) {
        if (!(host instanceof DeviceTile tile) || host.robot()) return;
        IInventory inventory = host.hardware();
        for (int slot = FIRST_CARD; slot < CARD_END; slot++) {
            if (isCard(inventory, slot)) {
                String key = host.machineId() + ":redstone:" + slot;
                out.add(
                    RpcDevice.forItem(key, "redstone", new RedstoneDevice(tile, slot), inventory.getStackInSlot(slot)));
            }
        }
    }

    public static void addDevices(MachineHost host, DeviceTile tile, List<RpcDevice> out) {
        if (BLOCK.equals(tile.kind())) {
            out.add(new RpcDevice(tile.deviceId(), "redstone", new RedstoneDevice(tile, -1)));
        }
    }

    /** Both vanilla power queries use the side as seen from the consuming block. */
    public static int power(IBlockAccess access, int x, int y, int z, int side) {
        if (access instanceof World world && !world.blockExists(x, y, z)) return 0;
        if (!(access.getTileEntity(x, y, z) instanceof DeviceTile tile) || tile.isInvalid()) return 0;
        return RedstoneSignals.forReceiver(
            tile.data()
                .getInteger(OUTPUT),
            tile.facing(),
            side);
    }

    public static void neighborChanged(DeviceTile tile) {
        if (!server(tile)) return;
        MachineHost host = tile instanceof MachineHost computer ? computer : tile.controller();
        if (host == null) return;
        int inputs = -1;
        for (RpcDevice device : host.rpcDevices()) {
            if (device.callbacks() instanceof RedstoneDevice redstone && redstone.tile == tile) {
                if (inputs < 0) inputs = readInputs(tile);
                redstone.updateInputs(device, inputs);
            }
        }
    }

    public static void hardwareChanged(MachineHost host) {
        if (host instanceof DeviceTile tile && server(tile)) updateOutput(tile, false);
    }

    /** Called after loading or rotating. The same local levels can now power different world positions. */
    public static void refresh(DeviceTile tile) {
        if (!server(tile)) return;
        updateOutput(tile, true);
        neighborChanged(tile);
    }

    public static void removed(World world, int x, int y, int z, Block block) {
        if (world.isRemote || !provides(Content.id(block))) return;
        // Vanilla updates the six adjacent blocks, but not the consumers behind a strongly powered block.
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            notifyBeyond(world, x, y, z, block, side);
        }
    }

    private static boolean server(DeviceTile tile) {
        if (tile == null || tile.isInvalid()) return false;
        World world = tile.getWorldObj();
        return world != null && !world.isRemote
            && world.blockExists(tile.xCoord, tile.yCoord, tile.zCoord)
            && provides(tile.kind());
    }

    private static boolean isCard(IInventory inventory, int slot) {
        return slot < inventory.getSizeInventory() && CARD.equals(Content.id(inventory.getStackInSlot(slot)));
    }

    static void validate(DeviceTile tile, int slot) {
        World world = tile.getWorldObj();
        if (!server(tile) || world.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) != tile
            || (slot >= 0 && (!(tile instanceof MachineHost host) || !isCard(host.hardware(), slot)))) {
            throw new IllegalStateException("redstone interface disconnected");
        }
    }

    static int load(DeviceTile tile, int slot) {
        return tile.data()
            .getInteger(slot < 0 ? OUTPUT : OUTPUT + slot) & RedstoneSignals.ALL;
    }

    static void write(DeviceTile tile, int slot, int levels) {
        if (slot < 0) {
            publish(tile, levels, false);
        } else {
            tile.data()
                .setInteger(OUTPUT + slot, levels);
            // Secondary cards retain their own outputs even when the visible face levels are unchanged.
            tile.getWorldObj()
                .markTileEntityChunkModified(tile.xCoord, tile.yCoord, tile.zCoord, tile);
            updateOutput(tile, false);
        }
    }

    private static void updateOutput(DeviceTile tile, boolean rotated) {
        if (!(tile instanceof MachineHost host)) {
            publish(tile, load(tile, -1), rotated);
            return;
        }
        IInventory inventory = host.hardware();
        publish(tile, selectCardOutput(tile.data(), slot -> isCard(inventory, slot)), rotated);
    }

    // Upstream ComputerBlockEntity uses the first RedstoneEmitter in slot order.
    // Further cards retain their own values and take over if the first is removed.
    static int selectCardOutput(NBTTagCompound data, IntPredicate installed) {
        int levels = -1;
        for (int slot = FIRST_CARD; slot < CARD_END; slot++) {
            if (installed.test(slot)) {
                if (levels < 0) levels = data.getInteger(OUTPUT + slot) & RedstoneSignals.ALL;
            } else {
                data.removeTag(OUTPUT + slot);
            }
        }
        return Math.max(0, levels);
    }

    private static void publish(DeviceTile tile, int levels, boolean rotated) {
        int previous = load(tile, -1);
        if (previous != levels) {
            tile.data()
                .setInteger(OUTPUT, levels);
            // TileEntity.markDirty() also scans comparators in unloaded chunks in 1.7.10.
            tile.getWorldObj()
                .markTileEntityChunkModified(tile.xCoord, tile.yCoord, tile.zCoord, tile);
            tile.getWorldObj()
                .markBlockForUpdate(tile.xCoord, tile.yCoord, tile.zCoord);
        }
        int changed = rotated && (previous | levels) != 0 ? RedstoneSignals.ALL : previous ^ levels;
        if (changed == 0) return;
        World world = tile.getWorldObj();
        int x = tile.xCoord;
        int y = tile.yCoord;
        int z = tile.zCoord;
        Block block = tile.getBlockType();
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            notifyLoaded(world, x + side.offsetX, y + side.offsetY, z + side.offsetZ, block);
        }
        for (int index = 0; index < RedstoneSignals.FACES; index++) {
            if (RedstoneSignals.level(changed, index) > 0) {
                notifyBeyond(
                    world,
                    x,
                    y,
                    z,
                    block,
                    RpcSide.byIndex(index)
                        .toGlobal(tile.facing()));
            }
        }
        // A powered solid block can feed the source's own input. Air cannot.
        neighborChanged(tile);
    }

    private static void notifyBeyond(World world, int x, int y, int z, Block block, ForgeDirection direction) {
        int nx = x + direction.offsetX;
        int ny = y + direction.offsetY;
        int nz = z + direction.offsetZ;
        if (!world.blockExists(nx, ny, nz)) return;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (side == direction.getOpposite()) continue;
            notifyLoaded(world, nx + side.offsetX, ny + side.offsetY, nz + side.offsetZ, block);
        }
    }

    private static void notifyLoaded(World world, int x, int y, int z, Block block) {
        if (world.blockExists(x, y, z)) world.notifyBlockOfNeighborChange(x, y, z, block);
    }

    static int readInputs(DeviceTile tile) {
        if (!server(tile)) return 0;
        World world = tile.getWorldObj();
        ForgeDirection front = tile.facing();
        int inputs = 0;
        for (int index = 0; index < RedstoneSignals.FACES; index++) {
            ForgeDirection side = RpcSide.byIndex(index)
                .toGlobal(front);
            int level = readSignal(
                world,
                tile.xCoord + side.offsetX,
                tile.yCoord + side.offsetY,
                tile.zCoord + side.offsetZ,
                side.ordinal());
            inputs = RedstoneSignals.withLevel(inputs, index, level);
        }
        return inputs;
    }

    /** Mirrors World.getIndirectPowerLevelTo while skipping unloaded neighbors of a conducting block. */
    private static int readSignal(World world, int x, int y, int z, int side) {
        if (!world.blockExists(x, y, z)) return 0;
        Block block = world.getBlock(x, y, z);
        if (!block.shouldCheckWeakPower(world, x, y, z, side)) {
            return block.isProvidingWeakPower(world, x, y, z, side);
        }
        int level = 0;
        for (ForgeDirection direction : ForgeDirection.VALID_DIRECTIONS) {
            int nx = x + direction.offsetX;
            int ny = y + direction.offsetY;
            int nz = z + direction.offsetZ;
            if (!world.blockExists(nx, ny, nz)) continue;
            level = Math.max(level, world.isBlockProvidingPowerTo(nx, ny, nz, direction.ordinal()));
            if (level >= 15) break;
        }
        return level;
    }
}
