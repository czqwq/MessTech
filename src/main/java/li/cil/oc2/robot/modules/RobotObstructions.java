/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.BlockCommandBlock;
import net.minecraft.block.BlockPistonBase;
import net.minecraft.block.BlockPistonExtension;
import net.minecraft.block.BlockPistonMoving;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import li.cil.oc2.robot.RobotEntity;

/** Recover from an ordinary solid block appearing inside a stationary robot. Never clear a preexisting building. */
public final class RobotObstructions {

    private int x;
    private int y;
    private int z;
    private int countdown;
    private boolean occupiedAir;

    public void reset() {
        countdown = 0;
        occupiedAir = false;
    }

    public void observe(RobotEntity robot) {
        if (!(robot.world() instanceof WorldServer world) || robot.owner() == null) {
            reset();
            return;
        }
        int cx = robot.x(), cy = robot.y(), cz = robot.z();
        AxisAlignedBB bounds = robot.boundingBox;
        if (bounds.minX < cx || bounds.minY < cy
            || bounds.minZ < cz
            || bounds.maxX > cx + 1
            || bounds.maxY > cy + 1
            || bounds.maxZ > cz + 1) {
            reset();
            return;
        }
        if (cx != x || cy != y || cz != z) reset();
        if (--countdown > 0) return;
        countdown = 20;
        x = cx;
        y = cy;
        z = cz;
        if (!world.blockExists(x, y, z)) {
            reset();
            return;
        }
        if (!transition(world.isAirBlock(x, y, z))) return;
        Block block = world.getBlock(x, y, z);
        int meta = world.getBlockMetadata(x, y, z);
        if (block instanceof BlockCommandBlock || block instanceof BlockPistonMoving
            || block instanceof BlockPistonExtension
            || block instanceof BlockPistonBase
            || block.getMaterial()
                .isLiquid()
            || block.getBlockHardness(world, x, y, z) < 0
            || block.hasTileEntity(meta)
            || world.getTileEntity(x, y, z) != null
            || world.captureBlockSnapshots
            || world.restoringBlockSnapshots
            || !world.capturedBlockSnapshots.isEmpty()) {
            return;
        }
        List<AxisAlignedBB> collisions = new ArrayList<>();
        block.addCollisionBoxesToList(world, x, y, z, bounds, collisions, robot);
        if (collisions.isEmpty()) return;
        RobotPlayer player = new RobotPlayer(world);
        player.prepare(robot);
        try {
            if (player.mayInteract(x, y, z, ForgeDirection.UP, PlayerInteractEvent.Action.LEFT_CLICK_BLOCK)
                && robot.x() == x
                && robot.y() == y
                && robot.z() == z
                && world.getBlock(x, y, z) == block
                && world.getBlockMetadata(x, y, z) == meta
                && player.getHeldItem() == null
                && block.canHarvestBlock(player, meta)) {
                player.theItemInWorldManager.tryHarvestBlock(x, y, z);
            }
        } finally {
            player.returnItems(robot, robot.selectedSlot());
        }
    }

    /** A denial or a block present at initial load must not turn into a recurring break attempt. */
    boolean transition(boolean air) {
        boolean appeared = occupiedAir && !air;
        occupiedAir = air;
        return appeared;
    }
}
