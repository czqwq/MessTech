/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.projector;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;
import org.lwjgl.input.Keyboard;

import li.cil.sedna.evdev.EvdevKeys;

public class ProjectionMeshTest {

    @Test
    public void theFlatWallCoversExactlyOneFourByThreeImage() {
        ProjectionMesh mesh = new ProjectionMesh();
        mesh.update((forward, right, up) -> forward == 7);
        assertEquals(1, mesh.faces.size());
        ProjectionMesh.Face face = mesh.faces.get(0);
        assertEquals(6.5, face.distance, 0);
        assertEquals(0, face.u0, 0);
        assertEquals(1, face.u1, 0);
        assertEquals(0, face.v0, 0);
        assertEquals(1, face.v1, 0);
        assertEquals(0, face.bottom, 0);
        assertEquals(face.right - face.left, face.top * 4.0 / 3.0, 1e-8);
        mesh.update((forward, right, up) -> forward == 7);
        assertSame(face, mesh.faces.get(0));
        mesh.update((forward, right, up) -> false);
        assertTrue(mesh.faces.isEmpty());
    }

    @Test
    public void aSideFaceShadowsTheWallAndNeverDrawsBehindIt() {
        ProjectionMesh mesh = new ProjectionMesh();
        mesh.update((forward, right, up) -> forward == 7 || forward == 3 && right == 1 && up == 0);
        assertEquals(6.5, depthAt(mesh, 0.6, 0.9), 0);
        assertEquals(0, depthAt(mesh, 0.7, 0.9), 0);
        assertEquals(2.5, depthAt(mesh, 0.8, 0.9), 0);
        assertEquals(6.5, depthAt(mesh, 0.8, 0.1), 0);
    }

    @Test
    public void allSixteenMountsScanTheCorrectOffAxisBlock() {
        int[] frontIds = { 0, 1, 2, 3, 4, 5, 0, 0, 0, 1, 1, 1, 2, 3, 4, 5 };
        int[] upIds = { 2, 3, 1, 1, 1, 1, 5, 3, 4, 4, 2, 5, 0, 0, 0, 0 };
        ProjectionMesh mesh = new ProjectionMesh();
        for (int meta = 0; meta < 16; meta++) {
            ForgeDirection front = ForgeDirection.getOrientation(frontIds[meta]);
            ForgeDirection up = ForgeDirection.getOrientation(upIds[meta]);
            int x = 6 * front.offsetX + up.offsetX + front.offsetY * up.offsetZ - front.offsetZ * up.offsetY;
            int y = 6 * front.offsetY + up.offsetY + front.offsetZ * up.offsetX - front.offsetX * up.offsetZ;
            int z = 6 * front.offsetZ + up.offsetZ + front.offsetX * up.offsetY - front.offsetY * up.offsetX;
            mesh.update(meta, (dx, dy, dz) -> dx == x && dy == y && dz == z);
            assertEquals("metadata " + meta, 1, mesh.faces.size());
            ProjectionMesh.Face face = mesh.faces.get(0);
            assertEquals(5.5, face.distance, 0);
            assertTrue(face.left > 0 && face.bottom > 0);
            assertEquals(meta >= 12, face.u0 > face.u1);
            assertEquals(meta >= 12, face.v0 > face.v1);
        }
    }

    @Test
    public void ceilingMountKeepsTextUprightEvenWhenTheWallIsUnchanged() {
        ProjectionMesh mesh = new ProjectionMesh();
        mesh.update(2, (x, y, z) -> z == -7);
        assertEquals(0, mesh.faces.get(0).u0, 0);
        mesh.update(12, (x, y, z) -> z == -7);
        ProjectionMesh.Face face = mesh.faces.get(0);
        assertEquals(1, face.u0, 0);
        assertEquals(0, face.u1, 0);
        assertEquals(1, face.v0, 0);
        assertEquals(0, face.v1, 0);
        assertEquals(255, face.alpha);
        mesh.update(12, (x, y, z) -> z == -16);
        assertTrue(mesh.faces.get(0).alpha > 0 && mesh.faces.get(0).alpha < 255);
    }

    private static double depthAt(ProjectionMesh mesh, double u, double v) {
        double depth = 0;
        for (ProjectionMesh.Face face : mesh.faces) {
            if (u >= face.u0 && u < face.u1 && v >= face.v0 && v < face.v1) {
                assertEquals(0, depth, 0);
                depth = face.distance;
            }
        }
        return depth;
    }

    @Test
    public void extendedKeysUseEvdevScancodes() {
        assertEquals(EvdevKeys.KEY_A, KeyboardMap.toLinux(Keyboard.KEY_A));
        assertEquals(EvdevKeys.KEY_KPDOT, KeyboardMap.toLinux(Keyboard.KEY_DECIMAL));
        assertEquals(EvdevKeys.KEY_KPENTER, KeyboardMap.toLinux(Keyboard.KEY_NUMPADENTER));
        assertEquals(EvdevKeys.KEY_RIGHTCTRL, KeyboardMap.toLinux(Keyboard.KEY_RCONTROL));
        assertEquals(EvdevKeys.KEY_RIGHTALT, KeyboardMap.toLinux(Keyboard.KEY_RMENU));
        assertEquals(EvdevKeys.KEY_PAGEUP, KeyboardMap.toLinux(Keyboard.KEY_PRIOR));
        assertEquals(EvdevKeys.KEY_F19, KeyboardMap.toLinux(Keyboard.KEY_F19));
        assertEquals(0, KeyboardMap.toLinux(Keyboard.KEY_NONE));
        assertEquals(0, KeyboardMap.toLinux(-1));
    }
}
