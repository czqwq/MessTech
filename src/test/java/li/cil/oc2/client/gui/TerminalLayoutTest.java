/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.gui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import li.cil.oc2.terminal.Terminal;

public class TerminalLayoutTest {

    @Test
    public void keepsWholeCellsAtCommonGuiSizes() {
        assertGrid(320, 240, 1, true);
        assertGrid(640, 480, 2, true);
        assertGrid(854, 480, 2, false);
        assertGrid(1280, 720, 3, false);
        assertGrid(1920, 1080, 5, false);
    }

    @Test
    public void prioritizesGridOverDecorativeBorders() {
        assertGrid(339, 192, 1, false);
        assertGrid(320, 211, 1, true);
        assertGrid(659, 384, 2, false);
        assertGrid(640, 403, 2, true);
        assertTrue(new TerminalLayout(354, 227).horizontal);
        assertFalse(new TerminalLayout(355, 227).horizontal);
    }

    @Test
    public void windowResizeFallbackStaysVisible() {
        for (int width : new int[] { 1, 150, 319, 339, 640 }) {
            for (int height : new int[] { 1, 18, 19, 20, 130, 192, 210, 211, 240 }) {
                TerminalLayout layout = new TerminalLayout(width, height);
                assertTrue(layout.width <= width && layout.height <= height);
                assertTrue(layout.gridX >= 0 && layout.gridY >= 0);
                assertTrue(layout.gridWidth > 0 && layout.gridX + layout.gridWidth <= layout.width);
                assertTrue(layout.gridHeight > 0 && layout.gridY + layout.gridHeight <= layout.height);
            }
        }
    }

    private static void assertGrid(int width, int height, int scale, boolean horizontal) {
        TerminalLayout layout = new TerminalLayout(width, height);
        assertEquals(horizontal, layout.horizontal);
        assertEquals(320 * scale, layout.gridWidth);
        assertEquals(192 * scale, layout.gridHeight);
        assertTrue(layout.width <= width && layout.height <= height);
        assertTrue(layout.gridX >= (horizontal ? 0 : TerminalLayout.BAR));
        assertTrue(layout.gridY + layout.gridHeight <= layout.height - (horizontal ? TerminalLayout.BAR : 0));
        for (int x = 0; x < layout.gridWidth; x++) {
            assertEquals(x / (4 * scale), layout.column(layout.gridX + x));
        }
        for (int y = 0; y < layout.gridHeight; y++) {
            assertEquals(y / (8 * scale), layout.row(layout.gridY + y));
        }
        // A release outside the frame still belongs to the nearest visible cell.
        assertEquals(0, layout.column(layout.gridX - 100));
        assertEquals(0, layout.row(layout.gridY - 100));
        assertEquals(Terminal.WIDTH - 1, layout.column(layout.width + 100));
        assertEquals(Terminal.HEIGHT - 1, layout.row(layout.height + 100));
    }
}
