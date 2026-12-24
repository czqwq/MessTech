/* SPDX-License-Identifier: MIT */

package li.cil.oc2.entity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.List;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.ai.EntityAIBase;
import net.minecraft.entity.passive.EntityOcelot;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.pathfinding.PathEntity;
import net.minecraft.pathfinding.PathPoint;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;

import org.junit.Test;

import li.cil.oc2.block.DeviceTile;

public class CatBehaviorTest {

    @Test
    public void seatedCatBlocksKeyboardUntilOwnerLeavesOrKeyboardIsCovered() {
        Room room = new Room();
        Cat cat = room.cat;
        EntityAIBase goal = attach(cat);
        cat.setTamed(false);
        assertFalse(goal.shouldExecute());
        cat.setTamed(true);
        cat.setSitting(true);
        assertFalse(goal.shouldExecute());
        cat.setSitting(false);
        sit(room, goal);
        assertTrue(CatBehavior.isCatSittingAt(room, 0, 65, 0));
        assertFalse(CatBehavior.isCatSittingAt(room, 0, 65, 1));
        room.covered = true;
        assertFalse(goal.continueExecuting());
        goal.resetTask();
        assertFalse(cat.isSitting());
        room.covered = false;
        sit(room, goal);
        cat.owner = null;
        cat.ticksExisted = 10;
        assertFalse(goal.continueExecuting());
        goal.resetTask();
        assertFalse(cat.isSitting());
    }

    @Test
    public void reloadingClearsOnlyAnAutomaticPose() {
        Room room = new Room();
        EntityAIBase goal = attach(room.cat);
        sit(room, goal);
        assertFalse(reload(room).isSitting());
        goal.resetTask();
        room.cat.func_70907_r()
            .setSitting(true);
        room.cat.setSitting(true);
        assertTrue(reload(room).isSitting());
    }

    @Test
    public void navigationWaitsForLoadedChunksAndRejectsPartialPaths() {
        Room room = new Room();
        room.cat.setPosition(3.5, 65, 0.5);
        EntityAIBase goal = attach(room.cat);
        room.now += 500;
        assertFalse(goal.shouldExecute());
        assertEquals(0, room.paths);
        room.loaded = true;
        room.partial = true;
        room.now += 500;
        assertFalse(goal.shouldExecute());
        assertEquals(1, room.paths);
        room.partial = false;
        assertFalse(goal.shouldExecute()); // No further scan before the cooldown.
        room.now += 500;
        assertTrue(goal.shouldExecute());
        assertEquals(2, room.paths);
    }

    private static EntityAIBase attach(Cat cat) {
        int original = cat.tasks.taskEntries.size();
        EntityJoinWorldEvent event = new EntityJoinWorldEvent(cat, cat.worldObj);
        CatBehavior.INSTANCE.onJoin(event);
        CatBehavior.INSTANCE.onJoin(event);
        assertEquals(original + 1, cat.tasks.taskEntries.size());
        return cat.tasks.taskEntries.get(original).action;
    }

    private static void sit(Room room, EntityAIBase goal) {
        room.now += 500;
        assertTrue(goal.shouldExecute());
        goal.startExecuting();
        goal.updateTask();
        assertTrue(room.cat.isSitting());
        assertTrue(goal.continueExecuting());
    }

    private static Cat reload(Room room) {
        NBTTagCompound tag = new NBTTagCompound();
        room.cat.writeToNBT(tag);
        Cat restored = new Cat(room);
        restored.readFromNBT((NBTTagCompound) tag.copy());
        assertTrue(restored.isSitting());
        attach(restored);
        return restored;
    }

    private static final class Cat extends EntityOcelot {

        EntityLivingBase owner = this;

        Cat(World world) {
            super(world);
            setTamed(true);
            func_152115_b(getUniqueID().toString());
            setPosition(0.5, 65.6875, 0.5);
            onGround = true;
        }

        @Override
        public EntityLivingBase getOwner() {
            return owner;
        }
    }

    private static final class Room extends World {

        final Cat cat = new Cat(this);
        final Chunk center = new Chunk(this, 0, 0);
        final DeviceTile keyboard = new DeviceTile() {

            @Override
            public String kind() {
                return "keyboard";
            }
        };
        boolean covered, loaded, partial;
        long now;
        int paths;

        Room() {
            super(
                null,
                "keyboard",
                new WorldProviderSurface(),
                new WorldSettings(0, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT),
                new Profiler());
            keyboard.setWorldObj(this);
            keyboard.yCoord = 65;
            center.chunkTileEntityMap.put(new ChunkPosition(0, 65, 0), keyboard);
        }

        @Override
        public Entity getEntityByID(int id) {
            return null;
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return null;
        }

        @Override
        protected int func_152379_p() {
            return 0;
        }

        @Override
        public long getTotalWorldTime() {
            return now;
        }

        @Override
        public boolean isAirBlock(int x, int y, int z) {
            return !covered;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            return keyboard;
        }

        @Override
        protected boolean chunkExists(int x, int z) {
            return loaded || x == 0 && z == 0;
        }

        @Override
        public Chunk getChunkFromChunkCoords(int x, int z) {
            if (!chunkExists(x, z)) throw new AssertionError("Loaded a chunk while looking for a keyboard");
            return x == 0 && z == 0 ? center : new Chunk(this, x, z);
        }

        @Override
        public <T> List<T> getEntitiesWithinAABB(Class<T> type, AxisAlignedBB box) {
            return cat.boundingBox.intersectsWith(box) ? Collections.singletonList(type.cast(cat))
                : Collections.emptyList();
        }

        @Override
        public PathEntity getEntityPathToXYZ(Entity entity, int x, int y, int z, float range, boolean open,
            boolean closed, boolean water, boolean swim) {
            paths++;
            return new PathEntity(new PathPoint[] { new PathPoint(partial ? x + 1 : x, y, z) });
        }
    }
}
