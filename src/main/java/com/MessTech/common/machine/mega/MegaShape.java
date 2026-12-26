package com.MessTech.common.machine.mega;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Coordinates follow the HTML model. The first slice faces the player, rows run from roof to floor, and the
 * controller is centered one block above the floor. Dots are skipped positions, not required air.
 */
enum MegaShape {

    CULTIVATION("cultivation", 47, 32, 43),
    EVOLUTION("evolution", 39, 39, 39),
    CIRCUIT("circuit", 47, 19, 31);

    static final String MAIN = "main";

    final int width;
    final int height;
    final int depth;
    final int horizontal;
    final int vertical;

    private final String resource;

    MegaShape(String name, int width, int height, int depth) {
        this.width = width;
        this.height = height;
        this.depth = depth;
        horizontal = width / 2;
        vertical = height - 2;
        resource = "/assets/messtech/structures/mega/" + name + ".shape";
    }

    /** StructureLib consumes the array when the definition is built. Only the definition needs to be cached. */
    String[][] read() {
        InputStream input = MegaShape.class.getResourceAsStream(resource);
        if (input == null) throw new IllegalStateException("Missing structure " + resource);
        String[][] shape = new String[depth][height];
        int controllers = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.US_ASCII))) {
            for (int z = 0; z < depth; z++) {
                if (z > 0 && !"".equals(reader.readLine())) throw invalid(z, 0);
                for (int y = 0; y < height; y++) {
                    String row = reader.readLine();
                    if (row == null || row.length() != width) throw invalid(z, y);
                    if (row.indexOf('~') >= 0) {
                        if (z != 0 || y != vertical
                            || row.indexOf('~') != horizontal
                            || row.lastIndexOf('~') != horizontal) throw invalid(z, y);
                        controllers++;
                    }
                    shape[z][y] = row.replace('.', ' ');
                }
            }
            if (controllers != 1 || reader.readLine() != null) throw invalid(depth, height);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + resource, e);
        }
        return shape;
    }

    private IllegalStateException invalid(int z, int y) {
        return new IllegalStateException("Invalid structure " + resource + " at slice " + z + ", row " + y);
    }
}
