package com.MessTech.common.machine.omega;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.lazy;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlock;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofChain;

import java.util.Arrays;
import java.util.BitSet;

import com.MessTech.common.machine.MTOmegaHadronCollider;
import com.MessTech.common.machine.OmegaStructureBase;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;

import gregtech.api.GregTechAPI;
import gregtech.api.casing.Casings;
import gtnhlanth.common.register.LanthItemList;

/**
 * Geometry shared by construction, holograms and validation. Coordinates follow docs/omega-lhc/preview.html:
 * the centre of the base is (0,0,0), south is +Z, and the controller faces south at (0,12,129).
 * A single shape lets StructureLib collapse all the unused space into skips, including the eight pipe corridors.
 */
public final class OmegaShape {

    public static final String PIECE = "main";
    public static final int X_OFFSET = 129;
    public static final int Y_OFFSET = 22;
    public static final int Z_OFFSET = 0;
    public static final int WIDTH = 259;
    public static final int HEIGHT = 35;
    public static final int DEPTH = 259;

    // The central chamber has no block-to-block path back to the controller when using automatic return.
    // Its separate shape is for periodic checks only and reuses the same cells as the full definition.
    public static final String TARGET = "target";
    private static final int TARGET_RADIUS = 15;
    public static final int TARGET_X_OFFSET = TARGET_RADIUS;
    public static final int TARGET_Y_OFFSET = Y_OFFSET;
    public static final int TARGET_Z_OFFSET = TARGET_RADIUS - DEPTH / 2;

    // Radial unit vectors in LHC module order: CMS, ATLAS, ALICE, LHCb.
    private static final int[] DX = { 0, 0, -1, 1 };
    private static final int[] DZ = { -1, 1, 0, 0 };
    private static final char[] DETECTOR = { 'B', 'K', 'I', 'O' };
    private static final char CASING = 'C', SHIELD = 'A', GLASS = 'G', BLUE = 'Q', IRIDIUM = 'S', VENT = 'V',
        ASSEMBLY = 'T', AMBER = 'D', PLATE = 'P', FUSION_COIL = 'L', SUPERCONDUCTOR = 'U';

    private static int[] occupiedColumns;
    private static int[] counts;

    // Scratch data exists only while adding the shape to the definition.
    private final char[][][] cells = new char[DEPTH][HEIGHT][WIDTH];
    private final BitSet columns = new BitSet(DEPTH * WIDTH);
    private final int[] totals = new int[128];

    private OmegaShape() {
        for (char[][] slice : cells) {
            for (char[] row : slice) Arrays.fill(row, ' ');
        }
        buildRings();
        for (int i = 0; i < DETECTOR.length; i++) {
            buildDetector(i);
            buildStation(i);
            buildArm(i);
        }
        buildChamber();
        buildPanel();
    }

    public static void addShapes(StructureDefinition.Builder<MTOmegaHadronCollider> builder) {
        OmegaShape shape = new OmegaShape();
        occupiedColumns = shape.columnOffsets();
        counts = shape.totals;
        builder.addShape(PIECE, shape.rows(WIDTH / 2))
            .addShape(TARGET, shape.rows(TARGET_RADIUS))
            .addElement(CASING, Casings.ColliderCasing.asElement())
            .addElement(SHIELD, Casings.ShieldedAcceleratorCasing.asElement())
            .addElement(GLASS, lazy(() -> ofBlock(LanthItemList.SHIELDED_ACCELERATOR_GLASS, 0)))
            .addElement(DETECTOR[0], Casings.CMSCasing.asElement())
            .addElement(DETECTOR[1], Casings.ATLASCasing.asElement())
            .addElement(DETECTOR[2], Casings.ALICECasing.asElement())
            // The upstream LHCb casing requires a UIV solenoid and a UIV Beam Crafter recipe.
            .addElement(
                DETECTOR[3],
                ofChain(Casings.UEVSolenoidSuperconductorCoil.asElement(), Casings.LHCbCasing.asElement()))
            .addElement(
                BLUE,
                ofChain(Casings.QuantumForceTransformerCoilCasing.asElement(), Casings.InfinityCoilBlock.asElement()))
            .addElement(IRIDIUM, Casings.AdvancedIridiumPlatedMachineCasing.asElement())
            .addElement(VENT, Casings.AdvancedFilterCasing.asElement())
            .addElement(ASSEMBLY, Casings.AssemblyLineCasing.asElement())
            // BlockCasings5 registers awakened draconium at 8. The 264 Casings alias incorrectly points at HSSS.
            .addElement(AMBER, lazy(() -> ofBlock(GregTechAPI.sBlockCasings5, 8)))
            .addElement(PLATE, Casings.FusionMachineCasing.asElement())
            .addElement(FUSION_COIL, Casings.FusionCoilBlock.asElement())
            .addElement(SUPERCONDUCTOR, Casings.SuperconductingCoilBlock.asElement());
    }

    /** Read-only pairs of controller-relative StructureLib (A,C) offsets. */
    public static int[] occupiedColumns() {
        OmegaStructureBase.definition();
        return occupiedColumns;
    }

    /** Number of locations of a given structure symbol after the overlapping pieces have been composed. */
    public static int count(char letter) {
        // A tooltip can be queried before the first machine is built. Trigger the lazy definition once.
        OmegaStructureBase.definition();
        return letter < counts.length ? counts[letter] : 0;
    }

    private int[] columnOffsets() {
        int[] offsets = new int[columns.cardinality() * 2];
        int n = 0;
        for (int k = columns.nextSetBit(0); k >= 0; k = columns.nextSetBit(k + 1)) {
            offsets[n++] = k % WIDTH - X_OFFSET;
            offsets[n++] = k / WIDTH - Z_OFFSET;
        }
        return offsets;
    }

    private String[][] rows(int radius) {
        int side = 2 * radius + 1;
        int startX = WIDTH / 2 - radius;
        int startZ = DEPTH / 2 - radius;
        String[][] rows = new String[side][HEIGHT];
        for (int c = 0; c < side; c++) {
            for (int b = 0; b < HEIGHT; b++) rows[c][b] = new String(cells[startZ + c][b], startX, side);
        }
        return rows;
    }

    private void put(int x, int y, int z, char material) {
        int a = x + X_OFFSET;
        int c = DEPTH / 2 - z;
        char[] row = cells[c][HEIGHT - 1 - y];
        if (row[a] != ' ') totals[row[a]]--;
        row[a] = material;
        totals[material]++;
        columns.set(c * WIDTH + a);
    }

    private void place(int module, int u, int y, int r, char material) {
        int x = DX[module];
        int z = DZ[module];
        put(x * r + z * u, y, z * r - x * u, material);
    }

    private static double band(double turns, int sectors) {
        double phase = turns * sectors;
        return Math.abs(phase - Math.round(phase));
    }

    private void buildRings() {
        for (int x = -126; x <= 126; x++) {
            for (int z = -126; z <= 126; z++) {
                double r = Math.hypot(x, z);
                if (r < 98 || r > 126) continue;
                double turns = Math.atan2(z, x) / (2 * Math.PI) + 1;
                double ribPhase = band(turns, 64);
                double bracePhase = band(turns, 16);
                boolean rib = ribPhase < .115;
                boolean brace = bracePhase < .065;
                boolean outer = r >= 113;
                int centreY = outer ? 13 : 10;
                double a = Math.abs(r - (outer ? 120 : 106));
                if (brace && r > 105 && r < 121) {
                    for (int y = 6; y < 10; y++) put(x, y, z, y == 9 ? PLATE : CASING);
                    if (bracePhase < .022) put(x, 10, z, BLUE);
                }
                double radius = brace ? 5.8 : rib ? 4.9 : 3.85;
                for (int h = -6; h <= 6; h++) {
                    int b = Math.abs(h);
                    double edge = Math.max(Math.max(a, b), (a + b) * .635);
                    if (edge > radius || edge < 2.35) continue;
                    char tile = CASING;
                    if (rib || brace) tile = ribPhase < .043 ? CASING : IRIDIUM;
                    else if ((b == 3 && a < 1.6) || (a > 2.7 && b <= 1)) tile = outer ? BLUE : AMBER;
                    else if ((b == 3 && a > 1.6) || (a > 3 && b == 2)) tile = PLATE;
                    else if (edge < 3) tile = SHIELD;
                    if (brace && h == 5 && a < 1.7) tile = VENT;
                    put(x, centreY + h, z, tile);
                }
                if (brace && a < 4.4) {
                    for (int y = 0; y < centreY - 3; y++) {
                        if (y < 3 || a < 2.6) put(x, y, z, y == 2 ? IRIDIUM : a > 1.5 ? SHIELD : CASING);
                    }
                }
            }
        }
    }

    private void buildDetector(int i) {
        char detector = DETECTOR[i];
        for (int u = -19; u <= 19; u++) {
            int a = Math.abs(u);
            boolean hoop = a == 8 || a == 9 || a == 15 || a == 16 || a == 19;
            double radius = a >= 17 ? 10.3 : hoop ? 13.5 : a <= 6 ? 12.5 : 11.5;
            for (int r = 98; r <= 128; r++) {
                for (int y = 0; y <= 26; y++) {
                    double d = Math.hypot(r - 113, y - 12);
                    if (d > radius || (d < 7.5 && a != 16 && a != 8)) continue;
                    char tile = hoop ? (a == 8 || a == 16 ? IRIDIUM : CASING) : detector;
                    if (!hoop && a < 8) tile = a <= 1 ? BLUE : a == 6 ? IRIDIUM : Math.abs(r - 113) < 3 ? VENT : GLASS;
                    if (a == 19) tile = d < 9 ? PLATE : CASING;
                    place(i, u, y, r, tile);
                }
            }
            if (a > 16) continue;
            for (int r = 99; r <= 127; r++) {
                boolean end = r < 104 || r > 122;
                if (a >= 12 || end) {
                    for (int y = 0; y < 5; y++) place(i, u, y, r, y == 4 ? PLATE : CASING);
                }
                if (a >= 12 && end) {
                    for (int y = 5; y < 19; y++) place(i, u, y, r, y == 16 ? detector : a == 16 ? IRIDIUM : CASING);
                }
            }
            if (a <= 10) {
                for (int r = 108; r <= 118; r++) {
                    if (a + Math.abs(r - 113) > 12) continue;
                    char cap = a <= 6 && Math.abs(r - 113) < 3 ? detector : IRIDIUM;
                    for (int y = 24; y <= 27; y++) place(i, u, y, r, y == 27 ? cap : y == 25 ? BLUE : CASING);
                }
            }
            if (a <= 11) buildNozzles(i, u);
        }
    }

    private void buildNozzles(int i, int u) {
        int a = Math.abs(u);
        for (int v = 12; v <= 16; v++) {
            for (int y = 7; y <= 17; y++) {
                int b = Math.abs(y - 12);
                if (a + b > 14) continue;
                char tile = b == 5 || a == 11 ? IRIDIUM : b == 4 ? SHIELD : CASING;
                if (a <= 1 && b <= 3) tile = BLUE;
                boolean socket = a >= 3 && a <= 7 && b <= 2;
                place(i, u, y, 113 + v, socket ? VENT : tile);
                if (socket) {
                    tile = b == 2 || a == 3 || a == 7 ? AMBER : ASSEMBLY;
                    if (a == 5 && b == 0 && v == 16) tile = port('1', i, u);
                }
                place(i, u, y, 113 - v, tile);
            }
        }
    }

    private static char port(char first, int i, int u) {
        return (char) (first + 2 * i + (u > 0 ? 1 : 0));
    }

    private void buildStation(int i) {
        for (int u = 68; u <= 92; u++) {
            for (int r = 68; r <= 92; r++) {
                double d = Math.hypot(u - 80, r - 80);
                if (d > 11) continue;
                for (int y = 0; y <= 23; y++) {
                    if ((y < 5 && d < 9) || (y >= 5 && y < 17 && d < 8)) continue;
                    if ((y > 19 && d > 8.5) || (y > 21 && d > 6)) continue;
                    char tile = y == 18 || y == 5 ? IRIDIUM : y == 15 || y == 20 ? BLUE : CASING;
                    if (y >= 19 && d < 5) tile = d < 2.5 ? BLUE : d < 4 ? VENT : PLATE;
                    if (y == 19 && d > 8) tile = IRIDIUM;
                    if (y < 18 && Math.min(Math.abs(u - 80), Math.abs(r - 80)) <= 1) tile = PLATE;
                    place(i, u, y, r, tile);
                }
            }
        }
    }

    private void buildArm(int i) {
        for (int r = 7; r <= 14; r++) {
            for (int u = -7; u <= 7; u++) {
                int a = Math.abs(u);
                for (int y = 1; y <= 18; y++) {
                    int b = Math.abs(y - 12);
                    if ((y < 6 && a < 5) || a + b > 12) continue;
                    char tile = a == 7 || b == 6 ? PLATE : CASING;
                    if (a >= 3 && b <= 2) {
                        tile = b == 2 || a == 3 || a == 7 ? BLUE : ASSEMBLY;
                        if (a == 5 && b == 0 && r == 14) tile = port('a', i, u);
                    }
                    if (a <= 1 && b < 3) tile = r == 14 && a == 0 && b == 0 ? FUSION_COIL : VENT;
                    if (y == 18) tile = a == 4 ? AMBER : a == 0 ? IRIDIUM : CASING;
                    place(i, u, y, r, tile);
                }
            }
        }
        for (int u = 8; u <= 12; u++) {
            for (int r = 8; r <= 12; r++) {
                int edge = Math.max(Math.abs(u - 10), Math.abs(r - 10));
                for (int y = 0; y <= 29; y++) {
                    if (y > 26 && edge > 1) continue;
                    char tile = u == 10 || r == 10 ? AMBER : CASING;
                    place(i, u, y, r, y >= 27 ? BLUE : y % 7 == 4 ? IRIDIUM : y % 7 == 3 ? PLATE : tile);
                }
            }
        }
    }

    private void buildChamber() {
        for (int x = -15; x <= 15; x++) {
            for (int z = -15; z <= 15; z++) {
                double d = Math.hypot(x, z);
                for (int y = 0; y < HEIGHT; y++) {
                    boolean flange = y == 4 || y == 5 || y == 17 || y == 18 || y == 22 || y == 23 || y == 28 || y == 29;
                    double radius = y < 4 ? 15.3 : y < 19 ? 10.8 : y < 25 ? 9.5 : y < 30 ? 8.2 : y < 33 ? 6 : 4.3;
                    if (d > radius || (d < radius - 2.2 && !flange && y > 3 && y < 34)) continue;
                    char tile;
                    if (y < 3) tile = CASING;
                    else if (y == 3) tile = IRIDIUM;
                    else if (flange) tile = d > radius - 1.3 ? IRIDIUM : CASING;
                    else if (y == 34) tile = d < 2.6 ? FUSION_COIL : CASING;
                    else if (y >= 19 && y < 28 && Math.min(Math.abs(x), Math.abs(z)) < 1.5) tile = SUPERCONDUCTOR;
                    else tile = y < 17 ? GLASS : y < 30 ? BLUE : AMBER;
                    put(x, y, z, tile);
                }
            }
        }
    }

    private void buildPanel() {
        for (int x = -9; x <= 9; x++) {
            for (int y = 9; y <= 15; y++) {
                char tile = y == 9 || y == 15 || Math.abs(x) == 9 ? IRIDIUM : 'E';
                if (y == 12) tile = x == 0 ? '~' : x == 8 ? 'F' : x == -8 ? 'E' : Math.abs(x) <= 2 ? BLUE : SHIELD;
                put(x, y, 129, tile);
            }
        }
    }
}
