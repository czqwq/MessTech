/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.render;

import static net.minecraftforge.common.util.ForgeDirection.DOWN;
import static net.minecraftforge.common.util.ForgeDirection.EAST;
import static net.minecraftforge.common.util.ForgeDirection.NORTH;
import static net.minecraftforge.common.util.ForgeDirection.SOUTH;
import static net.minecraftforge.common.util.ForgeDirection.UP;
import static net.minecraftforge.common.util.ForgeDirection.WEST;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import li.cil.oc2.block.DeviceOrientation;

public class DeviceOrientationTest {

    @Test
    public void preservesOriginalFacingAndNormalizesInvalidSaves() {
        for (ForgeDirection facing : ForgeDirection.VALID_DIRECTIONS) {
            int meta = facing.ordinal();
            assertEquals(facing, DeviceOrientation.facing("terminal", meta));
            assertEquals(facing, DeviceOrientation.facing("network_connector", meta));
            assertEquals(facing.offsetY == 0 ? facing : NORTH, DeviceOrientation.facing("computer", meta));
        }
        assertEquals(NORTH, DeviceOrientation.up("terminal", 0));
        assertEquals(SOUTH, DeviceOrientation.up("terminal", 1));
        assertEquals(EAST, DeviceOrientation.right("computer", 2));
        for (int meta : new int[] { -1, 16, 255 }) {
            assertEquals(NORTH, DeviceOrientation.facing("projector", meta));
            assertEquals(UP, DeviceOrientation.up("projector", meta));
        }
        for (int meta = 6; meta <= 15; meta++) {
            assertEquals(NORTH, DeviceOrientation.facing("computer", meta));
            assertEquals(NORTH, new BlockModel.Rotation("computer", meta).rotate(NORTH));
        }
    }

    @Test
    public void meshAndOverlaysAgreeOnAllMounts() {
        ForgeDirection[] tops = { NORTH, SOUTH, UP, UP, UP, UP, EAST, SOUTH, WEST, WEST, NORTH, EAST, DOWN, DOWN, DOWN,
            DOWN };
        ForgeDirection[] fronts = { DOWN, UP, NORTH, SOUTH, WEST, EAST, DOWN, DOWN, DOWN, UP, UP, UP, NORTH, SOUTH,
            WEST, EAST };
        for (String kind : new String[] { "terminal", "flash_drive", "projector" }) {
            for (int meta = 0; meta < 16; meta++) {
                assertEquals(meta, DeviceOrientation.encode(kind, fronts[meta], tops[meta]));
                assertEquals(fronts[meta], DeviceOrientation.facing(kind, meta));
                assertEquals(tops[meta], DeviceOrientation.up(kind, meta));
                BlockModel.Rotation rotation = new BlockModel.Rotation(kind, meta);
                assertEquals(fronts[meta], rotation.rotate(NORTH));
                assertEquals(tops[meta], rotation.rotate(UP));
                assertEquals(DeviceOrientation.right(kind, meta), rotation.rotate(EAST));
            }
        }
    }

    @Test
    public void connectorsAndCablePartsUseTheirOwnModelAxes() {
        for (int meta = 0; meta < 12; ++meta) {
            ForgeDirection front = DeviceOrientation.facing("network_connector", meta);
            ForgeDirection up = DeviceOrientation.up("network_connector", meta);
            assertEquals(meta, DeviceOrientation.encode("network_connector", front, up));
            assertEquals(front, new BlockModel.Rotation("network_connector", meta).rotate(UP));
        }
        for (String kind : new String[] { "cable_link", "cable_plug", "cable_support", "cable_straight" }) {
            for (ForgeDirection facing : ForgeDirection.VALID_DIRECTIONS) {
                assertEquals(facing, new BlockModel.Rotation(kind, facing.ordinal()).rotate(SOUTH));
            }
        }
    }

    @Test
    public void frontPanelDistinguishesBusFaults() {
        String base = "gui.oc2.computer.bus_state.";
        assertFalse(DeviceRenderer.statusVisible("", 250));
        assertTrue(DeviceRenderer.statusVisible(base + "incomplete", 0));
        assertTrue(DeviceRenderer.statusVisible("gui.oc2.computer.error.not_enough_energy", 0));
        assertFalse(DeviceRenderer.statusVisible(base + "too_complex", 999));
        assertTrue(DeviceRenderer.statusVisible(base + "too_complex", 1000));
        assertFalse(DeviceRenderer.statusVisible(base + "multiple_controllers", 249));
        assertTrue(DeviceRenderer.statusVisible(base + "multiple_controllers", 250));
        assertFalse(DeviceRenderer.statusVisible(base + "multiple_controllers", 500));
    }

    @Test
    public void cableRemainsVisibleFromEitherEndpoint() {
        assertTrue(NetworkCableRenderer.visible(95, 0, 0, 15, 0, 0));
        assertTrue(NetworkCableRenderer.visible(110, 0, 0, -15, 0, 0));
        assertFalse(NetworkCableRenderer.visible(115, 0, 0, -15, 0, 0));
        assertFalse(NetworkCableRenderer.visible(100, 0, 0, 0, 1, 0));
        assertFalse(NetworkCableRenderer.visible(0, 0, 0, 0, 0, 0));
    }
}
