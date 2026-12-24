/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import net.minecraft.entity.Entity;
import net.minecraft.profiler.Profiler;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraftforge.event.world.ChunkEvent;

import org.junit.Test;

public class RobotCargoAccessTest {

    @Test
    public void onlyPlacedRobotsExposeTheirSeparateCargoAndTank() {
        RobotEntity robot = new RobotEntity(new TestWorld());
        assertFalse(robot.canAccessCargo());
        robot.addedToChunk = true;
        assertFalse(robot.running());
        assertTrue(robot.canAccessCargo());
        assertNotSame(robot.robotTool(), robot.robotCargo());
        assertNotSame(robot.hardware(), robot.robotCargo());
        assertEquals(
            12,
            robot.robotCargo()
                .getSizeInventory());
        assertEquals(
            12000,
            robot.tank()
                .getCapacity());
        robot.addedToChunk = false;
        assertFalse(robot.canAccessCargo());
        robot.setDead();
        robot.addedToChunk = true;
        assertFalse(robot.canAccessCargo());
        robot.isDead = false;
        assertFalse(robot.canAccessCargo());
    }

    @Test
    public void movingAcrossCellsChangesTheTargetAtTheRobotCentre() {
        RobotEntity robot = new RobotEntity(new TestWorld());
        robot.machine()
            .start();
        robot.addedToChunk = true;
        assertTrue(
            robot.machine()
                .isStarting());
        assertTrue(robot.canAccessCargo());
        robot.setPosition(-0.01, 63.55, 15.99);
        assertEquals(-1, robot.x());
        assertEquals(63, robot.y());
        assertEquals(15, robot.z());
        robot.setPosition(0.01, 63.57, 16.01);
        assertEquals(0, robot.x());
        assertEquals(64, robot.y());
        assertEquals(16, robot.z());
        assertTrue(robot.canAccessCargo());
    }

    @Test
    public void dormantChunkRejectsTransfersEvenWhileTheEntityIsStillPresent() {
        World world = new TestWorld();
        RobotEntity robot = new RobotEntity(world);
        Chunk chunk = new Chunk(world, 0, 0);
        chunk.addEntity(robot);
        assertTrue(robot.canAccessCargo());
        new RobotEntity.ChunkListener().onChunkUnload(new ChunkEvent.Unload(chunk));
        assertTrue(robot.addedToChunk);
        assertTrue(robot.isEntityAlive());
        assertFalse(robot.canAccessCargo());
    }

    private static final class TestWorld extends World {

        TestWorld() {
            super(
                null,
                "Robot",
                new WorldProviderSurface(),
                new WorldSettings(0, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT),
                new Profiler());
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
        public Entity getEntityByID(int id) {
            return null;
        }
    }
}
