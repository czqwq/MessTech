/* SPDX-License-Identifier: MIT */

package li.cil.oc2.block;

import static net.minecraftforge.common.util.ForgeDirection.DOWN;
import static net.minecraftforge.common.util.ForgeDirection.EAST;
import static net.minecraftforge.common.util.ForgeDirection.NORTH;
import static net.minecraftforge.common.util.ForgeDirection.SOUTH;
import static net.minecraftforge.common.util.ForgeDirection.UP;
import static net.minecraftforge.common.util.ForgeDirection.WEST;
import static org.junit.Assert.assertEquals;

import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

public class DevicePlacementTest {

    @Test
    public void horizontalFacingUsesThePlacerAndWrapsYaw() {
        assertEquals(NORTH, DevicePlacement.horizontal(-720));
        assertEquals(EAST, DevicePlacement.horizontal(45));
        assertEquals(WEST, DevicePlacement.horizontal(-90));
        assertEquals(SOUTH, DevicePlacement.horizontal(540));
        for (String kind : new String[] { "terminal", "flash_drive", "computer", "disk_drive", "keyboard" }) {
            for (ForgeDirection side : new ForgeDirection[] { UP, DOWN }) {
                assertEquals(EAST.ordinal(), DevicePlacement.orient(kind, side, .5f, .5f, .5f, 90, 90, false));
            }
        }
    }

    @Test
    public void wallEdgeAndBusAttachmentUseDifferentFrontAndTop() {
        for (String kind : new String[] { "terminal", "flash_drive" }) {
            assertMount(kind, WEST, UP, DevicePlacement.orient(kind, NORTH, .9f, .5f, 0, 180, 0, false));
            assertMount(kind, EAST, UP, DevicePlacement.orient(kind, NORTH, .1f, .5f, 0, 180, 0, false));
            assertMount(kind, DOWN, WEST, DevicePlacement.orient(kind, WEST, 0, .95f, .48f, 90, 0, false));
            assertMount(kind, UP, SOUTH, DevicePlacement.orient(kind, SOUTH, .48f, .05f, 1, 90, 0, false));
        }
        for (String kind : new String[] { "flash_drive", "network_connector" }) {
            assertMount(kind, NORTH, UP, DevicePlacement.orient(kind, NORTH, .9f, .5f, 0, 180, 0, true));
            assertMount(kind, DOWN, EAST, DevicePlacement.orient(kind, DOWN, .5f, 0, .5f, 90, 0, true));
            assertMount(kind, UP, WEST, DevicePlacement.orient(kind, UP, .5f, 1, .5f, 90, 0, true));
        }
    }

    @Test
    public void projectorUsesNearestLookAxisAndCeilingRoll() {
        assertMount("projector", NORTH, UP, DevicePlacement.orient("projector", UP, 0, 0, 0, 0, 40, false));
        assertMount("projector", EAST, DOWN, DevicePlacement.orient("projector", DOWN, 0, 0, 0, 90, -10, false));
        assertMount("projector", UP, EAST, DevicePlacement.orient("projector", DOWN, 0, 0, 0, 45, 40, false));
        assertMount("projector", DOWN, WEST, DevicePlacement.orient("projector", WEST, 0, 0, 0, 90, -85, false));
    }

    @Test
    public void rotatingFourTimesPreservesEveryMountedOrientation() {
        for (String kind : new String[] { "projector", "terminal", "flash_drive" }) {
            for (int meta = 0; meta < 16; ++meta) {
                for (ForgeDirection axis : new ForgeDirection[] { UP, DOWN }) {
                    int rotated = meta;
                    for (int i = 0; i < 4; ++i) {
                        rotated = DeviceOrientation.encode(
                            kind,
                            DeviceOrientation.facing(kind, rotated)
                                .getRotation(axis),
                            DeviceOrientation.up(kind, rotated)
                                .getRotation(axis));
                    }
                    assertEquals(meta, rotated);
                }
            }
        }
    }

    private static void assertMount(String kind, ForgeDirection front, ForgeDirection top, int metadata) {
        assertEquals(front, DeviceOrientation.facing(kind, metadata));
        assertEquals(top, DeviceOrientation.up(kind, metadata));
    }
}
