/* SPDX-License-Identifier: MIT */

package li.cil.oc2.energy;

import static net.minecraftforge.common.util.ForgeDirection.DOWN;
import static net.minecraftforge.common.util.ForgeDirection.UNKNOWN;
import static net.minecraftforge.common.util.ForgeDirection.UP;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.List;

import net.minecraft.client.multiplayer.ChunkProviderClient;
import net.minecraft.entity.Entity;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.ChunkEvent;

import org.junit.Test;

import cofh.api.energy.IEnergyHandler;
import cofh.api.energy.IEnergyReceiver;
import li.cil.oc2.Config;
import li.cil.oc2.block.ComputerTile;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.robot.RobotEntity;

public class EnergyAdapterTest {

    @Test
    public void chargerSimulatesAndCommitsOnlyWhatFits() {
        Room room = new Room();
        IEnergyHandler storage = room.device("charger");
        assertEquals(100, storage.receiveEnergy(UNKNOWN, 100, true));
        assertEquals(0, storage.getEnergyStored(UP));
        assertEquals(100, storage.receiveEnergy(DOWN, 100, false));
        assertEquals(100, storage.extractEnergy(UP, 100, true));
        assertEquals(100, storage.getEnergyStored(UNKNOWN));
        assertEquals(0, storage.extractEnergy(UP, -1, false));
        assertEquals(40, storage.extractEnergy(UP, 40, false));
        assertEquals(60, storage.getEnergyStored(DOWN));
        assertEquals(60, storage.extractEnergy(DOWN, Integer.MAX_VALUE, false));
        assertEquals(0, storage.getEnergyStored(UP));
        assertEquals(Config.chargerEnergyStorage, storage.receiveEnergy(DOWN, Integer.MAX_VALUE, false));
        room.isRemote = true;
        assertEquals(0, storage.extractEnergy(DOWN, 10, false));
        assertEquals(Config.chargerEnergyStorage, storage.getEnergyStored(UP));
    }

    @Test
    public void onlyEnabledChargersCanSupplyPower() {
        Room room = new Room();
        ComputerTile computer = new ComputerTile();
        computer.setWorldObj(room);
        for (DeviceTile tile : new DeviceTile[] { computer, room.device("projector"),
            room.device("internet_gateway") }) {
            assertEquals(100, tile.receiveEnergy(UP, 100, false));
            assertFalse(tile.canExtractEnergy());
            assertEquals(0, tile.extractEnergy(UP, 100, true));
            assertEquals(0, tile.extractEnergy(UP, 100, false));
            assertEquals(100, tile.energy());
        }
        DeviceTile charger = room.device("charger");
        assertEquals(100, charger.receiveEnergy(UP, 100, false));
        int rate = Config.chargerEnergyPerTick;
        try {
            Config.chargerEnergyPerTick = 0;
            assertFalse(charger.canExtractEnergy());
            assertFalse(charger.canConnectEnergy(UP));
            assertEquals(0, charger.extractEnergy(UP, 100, false));
            assertEquals(100, charger.energy());
        } finally {
            Config.chargerEnergyPerTick = rate;
        }
        charger.onChunkUnload();
        assertFalse(charger.canExtractEnergy());
        assertEquals(0, charger.extractEnergy(UP, 100, true));
        assertEquals(0, charger.extractEnergy(UP, 100, false));
        assertEquals(100, charger.energy());
        charger.validate();
        assertEquals(100, charger.extractEnergy(UP, 100, false));
    }

    @Test
    public void robotReceivesOneWirelessOfferAndSharesItsMachineBalance() {
        Room room = new Room();
        RobotEntity robot = new RobotEntity(room);
        room.above = robot;
        robot.setPosition(0.5, 65.0625, 0.5);
        IEnergyReceiver receiver = robot;
        assertFalse(receiver.canConnectEnergy(UP));
        robot.addedToChunk = true;
        assertTrue(receiver.canConnectEnergy(DOWN));
        assertEquals(Config.robotEnergyStorage, receiver.getMaxEnergyStored(DOWN));
        assertEquals(100, receiver.receiveEnergy(UP, 100, true));
        assertEquals(0, robot.energy());
        assertEquals(100, receiver.receiveEnergy(UP, 100, false));
        DeviceTile source = room.device("charger");
        int rate = Config.chargerEnergyPerTick;
        assertEquals(2 * rate, source.receiveEnergy(DOWN, 2 * rate, false));
        for (int tick = 0; tick < 5; tick++) Energy.tick(source);
        assertEquals(rate, source.energy());
        assertEquals(rate + 100, receiver.getEnergyStored(UNKNOWN));
        assertEquals(robot.energy(), receiver.getEnergyStored(DOWN));
        room.isRemote = true;
        assertEquals(0, receiver.receiveEnergy(UP, 1, false));
        room.isRemote = false;
        robot.addedToChunk = false;
        assertEquals(0, PowerAdapters.receive(robot, DOWN, 1));
        robot.addedToChunk = true;
        robot.isDead = true;
        assertEquals(0, receiver.receiveEnergy(UP, 1, true));
        assertEquals(0, receiver.receiveEnergy(UP, 1, false));
        assertEquals(rate + 100, robot.energy());
    }

    @Test
    public void cachedRobotReceiverCannotChargeDisabledOrSuspendedMachine() {
        Room room = new Room();
        RobotEntity robot = new RobotEntity(room);
        robot.setPosition(0.5, 65.0625, 0.5);
        Chunk chunk = new Chunk(room, 0, 0);
        chunk.addEntity(robot);
        assertEquals(100, robot.receiveEnergy(UNKNOWN, 100, false));
        int capacity = Config.robotEnergyStorage;
        try {
            Config.robotEnergyStorage = 0;
            assertFalse(robot.canConnectEnergy(UP));
            assertEquals(0, robot.receiveEnergy(DOWN, 1, false));
        } finally {
            Config.robotEnergyStorage = capacity;
        }
        new RobotEntity.ChunkListener().onChunkUnload(new ChunkEvent.Unload(chunk));
        assertFalse(robot.canConnectEnergy(UP));
        assertEquals(0, robot.receiveEnergy(DOWN, 1, true));
        assertEquals(0, PowerAdapters.receive(robot, DOWN, 1));
        assertEquals(100, robot.energy());
    }

    @Test
    public void noWirelessChargerLoopOrReentrantDischarge() {
        Room room = new Room();
        DeviceTile source = room.device("charger");
        room.target = room.device("charger");
        source.receiveEnergy(DOWN, 200, false);
        for (int tick = 0; tick < 5; tick++) Energy.tick(source);
        assertEquals(200, source.energy());
        assertEquals(0, ((DeviceTile) room.target).energy());
        room.target = new DeviceTile() {

            @Override
            public String kind() {
                return "projector";
            }

            @Override
            public int receiveEnergy(ForgeDirection side, int amount, boolean simulate) {
                assertEquals(0, source.extractEnergy(UP, amount, false));
                return super.receiveEnergy(side, 50, simulate);
            }
        };
        room.target.setWorldObj(room);
        Energy.tick(source);
        assertEquals(50, ((DeviceTile) room.target).energy());
        assertEquals(150, source.extractEnergy(DOWN, 200, false));
    }

    private static final class Room extends World {

        private TileEntity target;
        private Entity above;

        Room() {
            super(
                null,
                "charger",
                new WorldProviderSurface(),
                new WorldSettings(0, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT),
                new Profiler());
            chunkProvider = createChunkProvider();
        }

        DeviceTile device(String name) {
            DeviceTile tile = new DeviceTile() {

                @Override
                public String kind() {
                    return name;
                }
            };
            tile.setWorldObj(this);
            tile.yCoord = 64;
            return tile;
        }

        @Override
        public Entity getEntityByID(int id) {
            return null;
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return new ChunkProviderClient(this);
        }

        @Override
        protected int func_152379_p() {
            return 0;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            return target;
        }

        @Override
        public List<Entity> getEntitiesWithinAABBExcludingEntity(Entity excluded, AxisAlignedBB box) {
            return above == null ? Collections.emptyList() : Collections.singletonList(above);
        }
    }
}
