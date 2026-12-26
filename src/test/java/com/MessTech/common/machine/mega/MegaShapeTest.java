package com.MessTech.common.machine.mega;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MegaShapeTest {

    @Test
    public void blueprintCoordinatesAndCountsMatchPreview() {
        check(MegaShape.CULTIVATION, 47, 32, 43, 14236, 7, 0, 2475);
        check(MegaShape.EVOLUTION, 39, 39, 39, 15271, 8, 0, 0);
        check(MegaShape.CIRCUIT, 47, 19, 31, 11682, 10, 18, 0);
    }

    private static void check(MegaShape model, int width, int height, int depth, int blocks, int ports, int rails,
        int tree) {
        String[][] slices = model.read();
        assertNotSame(slices, model.read());
        assertEquals(depth, slices.length);
        assertEquals('~', slices[0][height - 2].charAt(width / 2));
        int count = 0, controllers = 0, hatches = 0, track = 0, optional = 0;
        for (int z = 0; z < depth; z++) {
            assertEquals(height, slices[z].length);
            for (int y = 0; y < height; y++) {
                String row = slices[z][y];
                assertEquals(width, row.length());
                for (int x = 0; x < width; x++) {
                    char block = row.charAt(x);
                    if (block == ' ') continue;
                    assertTrue(Character.isLetter(block) || block == '~');
                    count++;
                    if (block == '~') controllers++;
                    if (block == 'H') hatches++;
                    if (block == 'l' || block == 'f') optional++;
                    if (block == 'R') {
                        assertEquals(height - 1, y);
                        assertEquals(8 + track / 9 * 14, z);
                        assertEquals(7 + track % 9 * 4, x);
                        track++;
                    }
                }
            }
        }
        assertEquals(1, controllers);
        assertEquals(blocks, count);
        assertEquals(ports, hatches);
        assertEquals(rails, track);
        assertEquals(tree, optional);
    }
}
