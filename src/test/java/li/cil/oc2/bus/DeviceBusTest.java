/* SPDX-License-Identifier: MIT */
package li.cil.oc2.bus;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import net.minecraft.util.AxisAlignedBB;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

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
