/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.UUID;

import net.minecraft.client.multiplayer.ChunkProviderClient;
import net.minecraft.entity.Entity;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityHopper;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraftforge.event.world.ChunkEvent;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import li.cil.oc2.Config;
import li.cil.oc2.device.world.WorldDevices;
import li.cil.oc2.item.HardwareItem;

public class RobotAutomationTest {

    private final boolean original = Config.ownerOnly;
    private final Room room = new Room();
    private final RobotEntity robot = new RobotEntity(room);
    private final ItemStack cargo = new ItemStack(new Item(), 3);

    @Before
    public void place() {
        Config.ownerOnly = false;
        room.current = robot;
        robot.setPosition(4.5, 64 + RobotEntity.BASE_OFFSET, 4.5);
        room.chunk.addEntity(robot);
        robot.robotCargo()
            .setInventorySlotContents(0, cargo);
    }

    @After
    public void restore() {
        Config.ownerOnly = original;
        robot.setDead();
    }

    @Test
    public void ownerProtectionHidesEvenACachedHopperViewButLeavesLocalCargoAvailable() {
        IInventory view = TileEntityHopper.func_145893_b(room, 4, 64, 4);
        assertSame(robot, view);
        assertEquals(12, view.getSizeInventory());
        Config.ownerOnly = true;
        assertHidden();
        UUID owner = UUID.randomUUID();
        robot.state()
            .owner(owner);
        assertTrue(WorldDevices.ownersMatch(Config.ownerOnly, owner, robot.owner()));
        assertFalse(WorldDevices.ownersMatch(Config.ownerOnly, UUID.randomUUID(), robot.owner()));
        assertTrue(robot.canAccessCargo());
        assertHidden();
        assertEquals(
            1,
            robot.robotCargo()
                .decrStackSize(0, 1).stackSize);
        assertEquals(2, cargo.stackSize);
        assertSame(cargo, TileEntityHopper.func_145889_a(view, cargo, 1));
        assertSame(
            cargo,
            robot.robotCargo()
                .getStackInSlot(0));
    }

    @Test
    public void vanillaHopperMergesSplitsAndExtractsOnlyCargoOnAllSixFaces() {
        ItemStack tool = new ItemStack(new Item());
        robot.robotTool()
            .setInventorySlotContents(0, tool);
        for (int face = 0; face < 6; face++) {
            int[] slots = robot.getAccessibleSlotsFromSide(face);
            assertEquals(12, slots.length);
            for (int i = 0; i < slots.length; i++) assertEquals(i, slots[i]);
            slots[0] = 100;
            assertEquals(0, robot.getAccessibleSlotsFromSide(face)[0]);
            assertTrue(robot.canInsertItem(0, cargo, face));
            assertTrue(robot.canExtractItem(0, cargo, face));
        }
        room.chunk.isModified = false;
        assertNull(TileEntityHopper.func_145889_a(robot, new ItemStack(cargo.getItem(), 1), 1));
        assertEquals(4, cargo.stackSize);
        assertTrue(room.chunk.isModified);
        assertNull(TileEntityHopper.func_145889_a(robot, new ItemStack(cargo.getItem(), 128), 5));
        assertEquals(64, cargo.stackSize);
        assertEquals(64, robot.getStackInSlot(1).stackSize);
        assertEquals(4, robot.getStackInSlot(2).stackSize);
        assertFalse(robot.canInsertItem(0, cargo, 1));
        robot.machine()
            .start();
        assertTrue(
            robot.machine()
                .isStarting());
        TileEntityHopper hopper = new TileEntityHopper() {

            @Override
            public void markDirty() {}
        };
        hopper.setWorldObj(room);
        hopper.xCoord = 4;
        hopper.yCoord = 63;
        hopper.zCoord = 4;
        assertTrue(TileEntityHopper.func_145891_a(hopper));
        assertEquals(1, hopper.getStackInSlot(0).stackSize);
        assertEquals(63, cargo.stackSize);
        assertSame(
            tool,
            robot.robotTool()
                .getStackInSlot(0));
    }

    @Test
    public void rejectsInvalidSlotsSidesAndNestedRobotsWithoutChangingTheStack() {
        assertEquals(0, robot.getAccessibleSlotsFromSide(-1).length);
        assertEquals(0, robot.getAccessibleSlotsFromSide(6).length);
        assertFalse(robot.canExtractItem(0, cargo, -1));
        assertFalse(robot.canInsertItem(0, cargo, 6));
        assertFalse(
            robot.canExtractItem(
                0,
                cargo.copy()
                    .setStackDisplayName("different"),
                1));
        assertNull(robot.decrStackSize(0, -1));
        assertNull(robot.decrStackSize(-1, 1));
        assertNull(robot.getStackInSlot(12));
        robot.setInventorySlotContents(12, cargo);
        ItemStack nested = new ItemStack(new HardwareItem("robot"));
        assertSame(nested, TileEntityHopper.func_145889_a(robot, nested, 1));
        robot.setInventorySlotContents(0, nested);
        robot.setInventorySlotContents(0, new ItemStack(new Item(), 65));
        assertEquals(3, cargo.stackSize);
        assertSame(cargo, robot.getStackInSlotOnClosing(0));
        assertNull(robot.getStackInSlot(0));
    }

    @Test
    public void movementSuspendsAnonymousAccessUntilTheRobotFitsInsideACell() {
        robot.setPosition(5, 64 + RobotEntity.BASE_OFFSET, 4.5);
        assertTrue(robot.canAccessCargo());
        assertHidden();
        robot.setPosition(5.5, 64.8, 4.5);
        assertHidden();
        robot.setPosition(16.5, 64 + RobotEntity.BASE_OFFSET, 4.5);
        assertHidden();
        robot.setPosition(5.5, 64 + RobotEntity.BASE_OFFSET, 4.5);
        assertNull(TileEntityHopper.func_145893_b(room, 4, 64, 4));
        assertSame(robot, TileEntityHopper.func_145893_b(room, 5, 64, 4));
        assertSame(cargo, robot.getStackInSlot(0));
    }

    @Test
    public void unavailableWorldOrStaleEntityRejectsEvenDirectWrites() {
        room.isRemote = true;
        assertHidden();
        room.isRemote = false;
        room.captureBlockSnapshots = true;
        assertHidden();
        room.captureBlockSnapshots = false;
        room.restoringBlockSnapshots = true;
        assertHidden();
        room.restoringBlockSnapshots = false;
        room.current = null;
        assertHidden();
        room.current = robot;
        assertSame(cargo, robot.getStackInSlot(0));
        new RobotEntity.ChunkListener().onChunkUnload(new ChunkEvent.Unload(room.chunk));
        assertTrue(robot.addedToChunk);
        assertHidden();
    }

    private void assertHidden() {
        assertEquals(0, robot.getSizeInventory());
        assertEquals(0, robot.getAccessibleSlotsFromSide(1).length);
        assertNull(robot.getStackInSlot(0));
        assertFalse(robot.canInsertItem(0, cargo, 1));
        assertFalse(robot.canExtractItem(0, cargo, 0));
        assertNull(robot.decrStackSize(0, 1));
        assertNull(robot.getStackInSlotOnClosing(0));
        robot.setInventorySlotContents(0, null);
        assertSame(
            cargo,
            robot.robotCargo()
                .getStackInSlot(0));
    }

    private static final class Room extends World {

        final Chunk chunk;
        Entity current;

        Room() {
            super(
                null,
                "robot",
                new WorldProviderSurface(),
                new WorldSettings(0, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT),
                new Profiler());
            chunkProvider = createChunkProvider();
            chunk = chunkProvider.loadChunk(0, 0);
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            return null;
        }

        @Override
        public Entity getEntityByID(int id) {
            return current != null && id == current.getEntityId() ? current : null;
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return new ChunkProviderClient(this);
        }

        @Override
        protected int func_152379_p() {
            return 0;
        }
    }
}
