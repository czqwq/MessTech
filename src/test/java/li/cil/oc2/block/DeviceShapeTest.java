/* SPDX-License-Identifier: MIT */

package li.cil.oc2.block;

import static net.minecraftforge.common.util.ForgeDirection.NORTH;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

public class DeviceShapeTest {

    private static final int X = -19;
    private static final int Y = 68;
    private static final int Z = 27;

    @Test
    public void boundedCollisionPartsFollowAllSixteenMounts() {
        for (String kind : new String[] { "projector", "terminal", "flash_drive", "keyboard", "network_connector",
            "computer" }) {
            double volume = -1;
            for (int meta = 0; meta < 16; ++meta) {
                DeviceShape shape = new DeviceShape(kind, meta);
                AxisAlignedBB bounds = shape.bounds(X, Y, Z);
                assertTrue(bounds.minX >= X && bounds.maxX <= X + 1);
                assertTrue(bounds.minY >= Y && bounds.maxY <= Y + 1);
                assertTrue(bounds.minZ >= Z && bounds.maxZ <= Z + 1);
                List<AxisAlignedBB> parts = new ArrayList<>();
                shape.collisions(X, Y, Z, null, parts);
                assertFalse(parts.isEmpty());
                double total = 0;
                for (int i = 0; i < parts.size(); ++i) {
                    AxisAlignedBB box = parts.get(i);
                    assertTrue(box.minX >= bounds.minX && box.maxX <= bounds.maxX);
                    assertTrue(box.minY >= bounds.minY && box.maxY <= bounds.maxY);
                    assertTrue(box.minZ >= bounds.minZ && box.maxZ <= bounds.maxZ);
                    for (int j = 0; j < i; ++j) assertFalse(
                        parts.get(j)
                            .intersectsWith(box));
                    total += (box.maxX - box.minX) * (box.maxY - box.minY) * (box.maxZ - box.minZ);
                }
                assertTrue(total > 0 && total <= 1);
                if (meta == 0) volume = total;
                else assertEquals(volume, total, 0);
            }
        }
    }

    @Test
    public void centerRayUsesTheVisibleSurfaceInsteadOfTheOuterBounds() {
        for (int meta = 0; meta < 16; meta++) {
            for (String kind : new String[] { "projector", "terminal", "flash_drive", "computer",
                "network_connector" }) {
                ForgeDirection front = DeviceOrientation.facing(kind, meta);
                Vec3 middle = Vec3.createVectorHelper(X + .5, Y + .5, Z + .5);
                Vec3 from = middle.addVector(front.offsetX, front.offsetY, front.offsetZ);
                Vec3 to = middle.addVector(-front.offsetX, -front.offsetY, -front.offsetZ);
                MovingObjectPosition hit = new DeviceShape(kind, meta).ray(X, Y, Z, from, to);
                assertNotNull(hit);
                assertEquals(X, hit.blockX);
                assertEquals(Y, hit.blockY);
                assertEquals(Z, hit.blockZ);
                assertEquals(front.ordinal(), hit.sideHit);
                int inset = switch (kind) {
                    case "projector" -> 2;
                    case "terminal" -> 10;
                    case "flash_drive" -> 8;
                    case "computer" -> 1;
                    default -> 7;
                };
                assertEquals(.5 + inset / 16d, from.distanceTo(hit.hitVec), 0);
            }
        }
    }

    @Test
    public void holesAndTwoKeyboardLevelsRemainSelectable() {
        DeviceShape projector = new DeviceShape("projector", NORTH.ordinal());
        for (double x : new double[] { .5, 15.5 }) {
            assertFalse(inside(projector, x, 4, 8));
            assertTrue(inside(projector, x, 4, 15));
            assertTrue(inside(projector, x, 7, 8));
        }
        assertFalse(inside(projector, 8, 8, 1));
        assertTrue(inside(projector, 3, 8, 1));
        DeviceShape computer = new DeviceShape("computer", NORTH.ordinal());
        assertTrue(inside(computer, 8, 5, .5));
        assertFalse(inside(computer, 8, 8, .5));
        assertTrue(inside(computer, 8, 8, 1.5));
        DeviceShape keyboard = new DeviceShape("keyboard", NORTH.ordinal());
        assertTrue(inside(keyboard, 8, 7, 7));
        assertFalse(inside(keyboard, 8, 9, 7));
        assertTrue(inside(keyboard, 8, 9, 9));
        assertFalse(inside(keyboard, 8, 12, 9));
        assertNull(
            keyboard.ray(
                X,
                Y,
                Z,
                Vec3.createVectorHelper(X + .5, Y + .9, Z - 1),
                Vec3.createVectorHelper(X + .5, Y + .9, Z + 2)));
    }

    private static boolean inside(DeviceShape shape, double x, double y, double z) {
        double dx = X + x / 16, dy = Y + y / 16, dz = Z + z / 16;
        AxisAlignedBB mask = AxisAlignedBB
            .getBoundingBox(dx - .001, dy - .001, dz - .001, dx + .001, dy + .001, dz + .001);
        List<AxisAlignedBB> hits = new ArrayList<>();
        shape.collisions(X, Y, Z, mask, hits);
        return !hits.isEmpty();
    }
}
