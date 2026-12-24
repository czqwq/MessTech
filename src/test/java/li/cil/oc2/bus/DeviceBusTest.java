/* SPDX-License-Identifier: MIT */
package li.cil.oc2.bus;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.UUID;

import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.util.AxisAlignedBB;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import li.cil.oc2.device.world.WorldDevices;

public class DeviceBusTest {

    @Test
    public void allCableConfigurationsKeepTheRightFacesAndPlateCount() {
        int states = 0;
        for (int wires = 0; wires < 64; wires++) {
            for (int plugs = 0; plugs < 64; plugs++) {
                if ((wires & plugs) != 0) continue;
                BusShape.Shape shape = BusShape.shape(true, wires, plugs);
                assertEquals(
                    1 + Integer.bitCount(wires) + 2 * Integer.bitCount(plugs),
                    shape.parts()
                        .size());
                assertEquals(wires | plugs, touchingFaces(shape.bounds()));
                // A stale wire bit cannot cover a newer plug on the same side.
                assertSame(shape, BusShape.shape(true, wires | plugs, plugs));
                states++;
            }
        }
        assertEquals(729, states);
    }

    @Test
    public void singlePlugKeepsTheMiddleOfAnEmptyCableBlockFree() {
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            BusShape.Shape plug = BusShape.shape(false, 0, side.flag);
            assertEquals(side.flag, touchingFaces(plug.bounds()));
            assertEquals(
                2,
                plug.parts()
                    .size());
            assertFalse(
                plug.bounds()
                    .intersectsWith(
                        BusShape.shape(true, 0, 0)
                            .bounds()));
        }
        AxisAlignedBB top = BusShape.shape(false, 0, ForgeDirection.UP.flag)
            .bounds();
        assertEquals(11.0 / 16, top.minY, 0);
        assertEquals(4.0 / 16, top.minX, 0);
        assertEquals(12.0 / 16, top.maxZ, 0);
    }

    @Test
    public void interfaceNamesMatchTheGuestEnumeratorAndAllowClearing() {
        assertTrue(BusLabel.valid(""));
        assertTrue(BusLabel.valid("input #1 / Fe~"));
        assertTrue(BusLabel.valid("0123456789abcdef0123456789abcdef"));
        assertFalse(BusLabel.valid("0123456789abcdef0123456789abcdef0"));
        assertFalse(BusLabel.valid("a\0b"));
        assertFalse(BusLabel.valid("test\t"));
        assertFalse(BusLabel.valid("label\u007f"));
        assertFalse(BusLabel.valid("é"));
        assertFalse(BusLabel.valid(null));
    }

    @Test
    public void onlyLightingOrExtinguishingTheSameVanillaFurnaceKeepsTheAddress() {
        String cold = "minecraft:furnace";
        String hot = "minecraft:lit_furnace";
        TileEntityFurnace furnace = new TileEntityFurnace();
        assertTrue(DeviceBus.furnaceVariant(cold, hot));
        assertTrue(DeviceBus.furnaceVariant(hot, cold));
        assertFalse(DeviceBus.furnaceVariant(cold, cold));
        assertFalse(DeviceBus.furnaceVariant(cold, "other:lit_furnace"));
        assertFalse(DeviceBus.furnaceVariant("other:furnace", hot));
        assertFalse(DeviceBus.furnaceVariant(null, hot));
        assertTrue(DeviceBus.sameTarget(null, furnace, null, furnace));
        assertFalse(DeviceBus.sameTarget(null, furnace, null, new TileEntityFurnace()));
        assertFalse(DeviceBus.sameTarget(null, furnace, null, null));
    }

    @Test
    public void burningFurnaceRemainsDiscoverableByItsOrdinaryRegistryName() {
        String cold = "minecraft:furnace";
        String hot = "minecraft:lit_furnace";
        TileEntityFurnace furnace = new TileEntityFurnace();
        assertArrayEquals(new String[] { cold, "smelter" }, DeviceBus.portAliases(cold, furnace, "smelter"));
        assertArrayEquals(new String[] { hot, cold, "smelter" }, DeviceBus.portAliases(hot, furnace, "smelter"));
        assertArrayEquals(new String[] { hot, cold }, DeviceBus.portAliases(hot, furnace, ""));
        assertArrayEquals(new String[] { hot, cold }, DeviceBus.portAliases(hot, furnace, cold));
        assertArrayEquals(new String[] { hot }, DeviceBus.portAliases(hot, null, ""));
    }

    @Test
    public void anotherComputerCanOnlyBeInspectedWithAccessAndNeverBecomesAMountedPeripheral() {
        UUID owner = new UUID(7, 9);
        UUID stranger = new UUID(2, 6);
        assertTrue(WorldDevices.ownersMatch(true, owner, new UUID(7, 9)));
        assertFalse(WorldDevices.ownersMatch(true, owner, null));
        assertFalse(WorldDevices.ownersMatch(true, null, null));
        assertFalse(WorldDevices.ownersMatch(true, owner, stranger));
        assertFalse(WorldDevices.ownersMatch(true, null, owner));
        assertTrue(WorldDevices.ownersMatch(false, owner, stranger));
        for (ForgeDirection facing : ForgeDirection.VALID_DIRECTIONS) {
            for (ForgeDirection face : ForgeDirection.VALID_DIRECTIONS) {
                assertFalse(DeviceBus.offers("computer", facing, face));
            }
        }
    }

    @Test
    public void drivesAndProjectorOfferTheirMappedDeviceOnlyAtTheBack() {
        for (ForgeDirection facing : ForgeDirection.VALID_DIRECTIONS) {
            for (ForgeDirection queried : ForgeDirection.VALID_DIRECTIONS) {
                boolean rear = facing.getOpposite() == queried;
                assertEquals(rear, DeviceBus.offers("disk_drive", facing, queried));
                assertEquals(rear, DeviceBus.offers("flash_drive", facing, queried));
                assertEquals(rear, DeviceBus.offers("projector", facing, queried));
                assertEquals(queried == ForgeDirection.DOWN, DeviceBus.offers("keyboard", facing, queried));
                assertTrue(DeviceBus.offers("redstone_interface", facing, queried));
                assertTrue(DeviceBus.offers("transposer", facing, queried));
                assertFalse(DeviceBus.offers("terminal", facing, queried));
                assertFalse(DeviceBus.offers("network_hub", facing, queried));
                assertFalse(DeviceBus.offers("bus_cable", facing, queried));
            }
        }
    }

    @Test
    public void targetingTheRimOrStemSelectsThePlateInsteadOfTheSurfaceNormal() {
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            for (ForgeDirection normal : ForgeDirection.VALID_DIRECTIONS) {
                if (normal == side || normal == side.getOpposite()) continue;
                for (int length : new int[] { 4, 7, 8 }) {
                    int radius = length == 4 ? 3 : 4;
                    double x = 0.5 + (length * side.offsetX + radius * normal.offsetX) / 16d;
                    double y = 0.5 + (length * side.offsetY + radius * normal.offsetY) / 16d;
                    double z = 0.5 + (length * side.offsetZ + radius * normal.offsetZ) / 16d;
                    assertEquals(side, BusCable.hit(normal, x, y, z));
                }
            }
        }
        assertEquals(ForgeDirection.EAST, BusCable.hit(ForgeDirection.EAST, 11d / 16, 11d / 16, 0.5));
        assertEquals(ForgeDirection.UP, BusCable.hit(ForgeDirection.UP, 11d / 16, 11d / 16, 0.5));
    }

    private static int touchingFaces(AxisAlignedBB box) {
        int mask = 0;
        if (box.minY == 0) mask |= ForgeDirection.DOWN.flag;
        if (box.maxY == 1) mask |= ForgeDirection.UP.flag;
        if (box.minZ == 0) mask |= ForgeDirection.NORTH.flag;
        if (box.maxZ == 1) mask |= ForgeDirection.SOUTH.flag;
        if (box.minX == 0) mask |= ForgeDirection.WEST.flag;
        if (box.maxX == 1) mask |= ForgeDirection.EAST.flag;
        return mask;
    }
}
