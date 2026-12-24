/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.gui;

import li.cil.oc2.terminal.Terminal;

/** GUI units. A 320 by 192 grid occupies the native font resolution at Minecraft GUI scale two. */
final class TerminalLayout {

    static final int BAR = 19;
    static final int BORDER = 8;
    private static final int GRID_WIDTH = Terminal.WIDTH * Terminal.CHAR_WIDTH / 2;
    private static final int GRID_HEIGHT = Terminal.HEIGHT * Terminal.CHAR_HEIGHT / 2;

    final int width, height;
    final int gridX, gridY, gridWidth, gridHeight;
    final boolean horizontal;

    TerminalLayout(int availableWidth, int availableHeight) {
        int side = Math.min((availableWidth - BAR) / GRID_WIDTH, availableHeight / GRID_HEIGHT);
        int bottom = Math.min(availableWidth / GRID_WIDTH, (availableHeight - BAR) / GRID_HEIGHT);
        int scale = Math.max(side, bottom);
        if (scale > 0) {
            gridWidth = scale * GRID_WIDTH;
            gridHeight = scale * GRID_HEIGHT;
        } else {
            // A resized window can briefly be smaller than vanilla's minimum GUI dimensions.
            gridWidth = Math.max(1, Math.min(availableWidth, (availableHeight - BAR) * GRID_WIDTH / GRID_HEIGHT));
            gridHeight = Math.max(1, gridWidth * GRID_HEIGHT / GRID_WIDTH);
        }

        // Prefer clipping a few decorative pixels to halving the font at 640x480.
        horizontal = availableWidth < gridWidth + BAR + 2 * BORDER
            && (availableWidth < gridWidth + BAR || availableHeight >= gridHeight + BAR + 2 * BORDER);
        int left = horizontal ? 0 : BAR;
        int below = horizontal ? BAR : 0;
        width = Math.min(availableWidth, gridWidth + left + 2 * BORDER);
        height = Math.min(availableHeight, gridHeight + below + 2 * BORDER);
        gridX = left + (width - left - gridWidth) / 2;
        gridY = Math.max(0, (height - below - gridHeight) / 2);
    }

    int column(int x) {
        return Math.max(0, Math.min(Terminal.WIDTH - 1, (x - gridX) * Terminal.WIDTH / gridWidth));
    }

    int row(int y) {
        return Math.max(0, Math.min(Terminal.HEIGHT - 1, (y - gridY) * Terminal.HEIGHT / gridHeight));
    }
}
