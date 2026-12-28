package com.MessTech.common.machine.tardis;

import static com.MessTech.common.machine.tardis.TardisBlueprint.CONTROLLER;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TardisPreviewMeshTest {

    @Test
    public void bothPreviewsUseOriginalCountsAndRealMaterialCoordinates() {
        check(TardisBlueprint.standard());
        check(TardisBlueprint.legacy());
    }

    private static void check(TardisBlueprint plan) {
        TardisPreviewMesh mesh = new TardisPreviewMesh(plan, -1);
        int total = 0, rectangles = 0;
        for (int id = 1; id < CONTROLLER; id++) {
            assertEquals(plan.count(id), mesh.counts[id]);
            total += mesh.counts[id];
            rectangles += mesh.faces[id].size();
            if (mesh.counts[id] == 0) continue;
            int p = mesh.samples[id];
            assertEquals(id, plan.material((p & 2047) - plan.radius, p >>> 22, (p >> 11 & 2047) - plan.radius));
        }
        assertEquals(plan.blocks - 6, total);
        assertTrue(rectangles > 0 && rectangles < total);
    }

    @Test
    public void slicedSurfaceKeepsEveryExposedTopAndBottomIncludingChunkEdges() {
        TardisBlueprint plan = TardisBlueprint.standard();
        for (int layer : new int[] { 0, plan.controllerY, plan.eyeY, plan.height - 1 }) {
            TardisPreviewMesh slice = new TardisPreviewMesh(plan, layer);
            int[] expected = new int[CONTROLLER];
            for (int z = -plan.radius; z <= plan.radius; z++) {
                for (int x = -plan.radius; x <= plan.radius; x++) {
                    int id = plan.material(x, layer, z);
                    if (id > 0 && id < CONTROLLER) expected[id]++;
                }
            }
            for (int id = 1; id < CONTROLLER; id++) {
                assertEquals(expected[id], slice.counts[id]);
                int[] area = new int[2];
                for (long face : slice.faces[id]) {
                    assertEquals(layer, face >>> 22 & 255);
                    int side = (int) (face >>> 30 & 7);
                    if (side < 2) area[side] += (int) ((face >>> 33 & 31) * (face >>> 38));
                }
                assertEquals(expected[id], area[0]);
                assertEquals(expected[id], area[1]);
            }
        }
    }
}
