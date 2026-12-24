/* SPDX-License-Identifier: MIT */

package li.cil.oc2.entity;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.ai.EntityAIBase;
import net.minecraft.entity.ai.EntityAITasks;
import net.minecraft.entity.passive.EntityOcelot;
import net.minecraft.pathfinding.PathEntity;
import net.minecraft.pathfinding.PathPoint;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.entity.player.EntityInteractEvent;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import li.cil.oc2.block.ComputerTile;
import li.cil.oc2.block.DeviceTile;

/** OC2's CatBehaviorGoal adapted to 1.7.10's tame ocelots and their separate sit command. */
public final class CatBehavior {

    private static final String TEMPORARY_POSE = "oc2:catAtDevice";
    private static final int SEARCH_RANGE = 8;
    private static final int PRIORITY = 7; // After owner commands, following and vanilla furniture.
    private static final double SPEED = 0.8;
    static final CatBehavior INSTANCE = new CatBehavior();

    private CatBehavior() {}

    public static void initialize() {
        MinecraftForge.EVENT_BUS.register(INSTANCE);
    }

    public static boolean isCatSittingAt(World world, int x, int y, int z) {
        AxisAlignedBB box = AxisAlignedBB.getBoundingBox(x, y, z, x + 1, y + 1, z + 1);
        for (EntityOcelot cat : world.getEntitiesWithinAABB(EntityOcelot.class, box)) {
            if (cat.isEntityAlive() && cat.isSitting()) return true;
        }
        return false;
    }

    private static Goal existingGoal(EntityOcelot cat) {
        for (EntityAITasks.EntityAITaskEntry entry : cat.tasks.taskEntries) {
            if (entry.action instanceof Goal goal) return goal;
        }
        return null;
    }

    @SubscribeEvent
    public void onJoin(EntityJoinWorldEvent event) {
        if (event.world.isRemote || !(event.entity instanceof EntityOcelot cat) || existingGoal(cat) != null) return;
        // EntityTameable saves the visible pose as an owner order. Undo only our own transient sitting pose.
        if (cat.getEntityData()
            .getBoolean(TEMPORARY_POSE)) {
            cat.getEntityData()
                .removeTag(TEMPORARY_POSE);
            cat.func_70907_r()
                .setSitting(false);
            cat.setSitting(false);
        }
        cat.tasks.addTask(PRIORITY, new Goal(cat));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onInteract(EntityInteractEvent event) {
        if (event.entityPlayer.worldObj.isRemote || !(event.target instanceof EntityOcelot cat)
            || !cat.func_152114_e(event.entityPlayer)
            || cat.isBreedingItem(event.entityPlayer.getHeldItem())) return;
        // Vanilla decides the new order from isSitting() after this event. Leave that value intact until resetTask.
        Goal goal = existingGoal(cat);
        if (goal != null) goal.dismissed = true;
    }

    private static final class Goal extends EntityAIBase {

        private final EntityOcelot cat;
        private long nextSearch;
        private int x, y, z;
        private ForgeDirection offset;
        private PathEntity path;
        private int walkingTicks, sittingTicks;
        private boolean posed, dismissed;

        Goal(EntityOcelot cat) {
            this.cat = cat;
            setMutexBits(7); // Movement, looking and jumping.
            nextSearch = cat.worldObj.getTotalWorldTime() + cat.getRNG()
                .nextInt(120);
        }

        @Override
        public boolean shouldExecute() {
            if (!cat.isTamed() || cat.isSitting() || !cat.onGround || cat.isInLove() || cat.getAttackTarget() != null)
                return false;
            long now = cat.worldObj.getTotalWorldTime();
            if (now < nextSearch) return false;
            nextSearch = now + 120
                + cat.getRNG()
                    .nextInt(120);
            if (!ownerNearby() || !findTarget()) return false;
            return reached() || (path = pathToTarget()) != null;
        }

        private boolean ownerNearby() {
            EntityLivingBase owner = cat.getOwner();
            // EntityAIFollowOwner cannot start while the visual sitting flag is set.
            return owner != null && cat.getDistanceSqToEntity(owner) < 100;
        }

        private boolean findTarget() {
            World world = cat.worldObj;
            int cx = MathHelper.floor_double(cat.posX);
            int cy = MathHelper.floor_double(cat.boundingBox.minY);
            int cz = MathHelper.floor_double(cat.posZ);
            List<DeviceTile> candidates = new ArrayList<>();
            // Inspect at most four loaded chunk maps. Do block and support checks only after iterating the maps.
            for (int i = (cx - SEARCH_RANGE) >> 4; i <= (cx + SEARCH_RANGE) >> 4; i++) {
                for (int j = (cz - SEARCH_RANGE) >> 4; j <= (cz + SEARCH_RANGE) >> 4; j++) {
                    if (!world.blockExists(i << 4, cy, j << 4)) continue;
                    for (TileEntity tile : world.getChunkFromChunkCoords(i, j).chunkTileEntityMap.values()) {
                        if (tile instanceof DeviceTile device && Math.abs(tile.xCoord - cx) <= SEARCH_RANGE
                            && Math.abs(tile.yCoord - cy) <= 1
                            && Math.abs(tile.zCoord - cz) <= SEARCH_RANGE
                            && (device instanceof ComputerTile || "keyboard".equals(device.kind())))
                            candidates.add(device);
                    }
                }
            }
            double nearest = Double.POSITIVE_INFINITY;
            for (DeviceTile device : candidates) {
                ForgeDirection side = seat(device);
                if (side == null) continue;
                int sx = device.xCoord + side.offsetX;
                int sz = device.zCoord + side.offsetZ;
                double distance = cat.getDistanceSq(sx + 0.5, device.yCoord + side.offsetY, sz + 0.5);
                if (distance >= nearest || isCatSittingAt(world, sx, device.yCoord, sz)) continue;
                nearest = distance;
                offset = side;
                x = device.xCoord;
                y = device.yCoord;
                z = device.zCoord;
            }
            return nearest < Double.POSITIVE_INFINITY;
        }

        private ForgeDirection seat(DeviceTile device) {
            World world = cat.worldObj;
            if (device.isInvalid() || device.getWorldObj() != world) return null;
            int bx = device.xCoord, by = device.yCoord, bz = device.zCoord;
            if (device instanceof ComputerTile computer) {
                if (!computer.machine()
                    .isRunning()) return null;
                ForgeDirection front = computer.facing();
                bx += front.offsetX;
                bz += front.offsetZ;
                if (by > 0 && world.blockExists(bx, by, bz)
                    && world.isAirBlock(bx, by, bz)
                    && world.isSideSolid(bx, by - 1, bz, ForgeDirection.UP, false)) return front;
            } else if ("keyboard".equals(device.kind()) && world.blockExists(bx, by + 1, bz)
                && world.isAirBlock(bx, by + 1, bz)) return ForgeDirection.UP;
            return null;
        }

        private PathEntity pathToTarget() {
            int cx = MathHelper.floor_double(cat.posX);
            int cz = MathHelper.floor_double(cat.posZ);
            // World.getEntityPathToXYZ constructs a ChunkCache over this entire area, including unloaded chunks.
            int sx = x + offset.offsetX, sy = y + offset.offsetY, sz = z + offset.offsetZ;
            float range = cat.getNavigator()
                .getPathSearchRange();
            if (!(range > 0 && range <= 128)) return null;
            int cache = (int) (range + 8.0F);
            // Legacy PathFinder also probes neighbors directly in the world, relative to the destination.
            int probe = MathHelper.ceiling_float_int(range) + 1;
            if (!cat.worldObj.checkChunksExist(cx - cache, y, cz - cache, cx + cache, y, cz + cache)
                || !cat.worldObj.checkChunksExist(sx - probe, y, sz - probe, sx + probe, y, sz + probe)) return null;
            PathEntity route = cat.getNavigator()
                .getPathToXYZ(sx, sy, sz);
            PathPoint end = route == null ? null : route.getFinalPathPoint();
            return end != null && end.xCoord == sx && end.yCoord == sy && end.zCoord == sz ? route : null;
        }

        @Override
        public void startExecuting() {
            dismissed = false;
            walkingTicks = 0;
            sittingTicks = 1200 + cat.getRNG()
                .nextInt(
                    1200 + cat.getRNG()
                        .nextInt(1200));
            if (path != null) cat.getNavigator()
                .setPath(path, SPEED);
        }

        @Override
        public boolean continueExecuting() {
            if (dismissed || !cat.isTamed()
                || cat.isInLove()
                || cat.getAttackTarget() != null
                || cat.hurtTime > 0
                || walkingTicks > 100
                || sittingTicks <= 0
                || !cat.worldObj.blockExists(x, y, z)) return false;
            if (cat.ticksExisted % 10 == 0 && !ownerNearby()) return false;
            return cat.worldObj.getTileEntity(x, y, z) instanceof DeviceTile device && seat(device) == offset;
        }

        private boolean reached() {
            if (!cat.onGround) return false;
            double dx = cat.posX - (x + offset.offsetX + 0.5);
            double dz = cat.posZ - (z + offset.offsetZ + 0.5);
            double feet = cat.boundingBox.minY - y;
            // A keyboard has two surfaces, at 8 and 11 pixels above the floor.
            return dx * dx + dz * dz <= 0.36
                && (offset == ForgeDirection.UP ? feet >= 0.49 && feet <= 0.70 : Math.abs(feet) < 0.1);
        }

        @Override
        public void updateTask() {
            if (reached()) {
                if (!posed) {
                    cat.getNavigator()
                        .clearPathEntity();
                    cat.getEntityData()
                        .setBoolean(TEMPORARY_POSE, true);
                    cat.setSitting(true);
                    posed = true;
                }
                if (offset != ForgeDirection.UP) cat.getLookHelper()
                    .setLookPosition(x + 0.5, y + 0.5, z + 0.5, 30, 30);
                sittingTicks--;
            } else if (posed) {
                dismissed = true;
            } else if (++walkingTicks % 20 == 0 && cat.getNavigator()
                .noPath()) {
                    path = pathToTarget();
                    if (path == null) dismissed = true;
                    else cat.getNavigator()
                        .setPath(path, SPEED);
                }
        }

        @Override
        public void resetTask() {
            if (posed) {
                cat.getEntityData()
                    .removeTag(TEMPORARY_POSE);
                cat.setSitting(false);
                posed = false;
            }
            if (path != null && cat.getNavigator()
                .getPath() == path) cat.getNavigator()
                    .clearPathEntity();
            path = null;
            nextSearch = cat.worldObj.getTotalWorldTime() + 120
                + cat.getRNG()
                    .nextInt(120);
        }
    }
}
