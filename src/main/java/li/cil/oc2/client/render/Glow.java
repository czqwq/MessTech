/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.render;

import net.minecraft.client.renderer.Tessellator;

/** Untextured indicator bands shared by the charger and robot. */
final class Glow {

    private Glow() {}

    static float pulse(long ticks, float partialTicks) {
        return (float) (0.5 + 0.5 * Math.sin((ticks % 40 + partialTicks) * Math.PI / 20));
    }

    static void box(float min, float bottom, float max, float top, float red, float green, float blue) {
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setColorOpaque_F(red, green, blue);
        t.setBrightness(0xF000F0);
        for (int[] face : BlockModel.CORNERS) {
            for (int corner : face) {
                t.addVertex(
                    (corner & 1) == 0 ? min : max,
                    (corner & 2) == 0 ? bottom : top,
                    (corner & 4) == 0 ? min : max);
            }
        }
        t.draw();
    }
}
