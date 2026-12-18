package com.MessTech.common.machine.AIC;

import java.nio.FloatBuffer;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.util.Vec3Impl;

/**
 * AIC 三道静态绕组环的结构数据（像 Tectech 神锻那样，环是独立的结构 piece，不再是纯渲染几何）。
 * <p>
 * 三级环等级直接复用神锻的 Graviton Flow Modulator 机壳：
 * <ul>
 * <li>环 I：{@code GodforgeCasings} meta 5（T1）</li>
 * <li>环 II：meta 6（T2）</li>
 * <li>环 III：meta 7（T3）</li>
 * </ul>
 * 环带之外用金块线圈凸包 + 萤石辉光点缀。每个等级都生成两份形状：
 * {@link #RING}（成型前的实体环）与 {@link #RING_AIR}（成型后清空环区域的空气校验形状），
 * 机器成型时用 AIR 版本清空实体环、关闭时用实体版本复原。
 */
public final class AICRingStructure {

    public static final int RING_COUNT = 3;
    public static final int CENTER_Y = 26;
    public static final int CENTER_Z = 20;
    /** 三级环的轴心 X（模型坐标），与 HTML 预览一致（145 长舰体）。 */
    public static final int[] CENTER_X = { 100, 113, 126 };
    /** 三级环的半径。 */
    public static final int[] RADIUS = { 14, 16, 14 };

    /** 环在轴向（X）上的半厚度：3 格宽。 */
    private static final int AXIAL_HALF = 1;
    /** 环的包围盒在径向留出的余量（线圈凸包最远到 R+3）。 */
    private static final int PADDING = 3;

    /** 环带方块字符：X/Y/Z = 神锻 T1/T2/T3 机壳；D = 金块线圈；E = 萤石辉光。 */
    private static final char[] BAND = { 'X', 'Y', 'Z' };

    /** 每级环的实体形状（raw，tower-first：[yIndex][zRow]，每行是 X 方向 3 个字符）。 */
    public static final String[][][] RING = new String[RING_COUNT][][];
    /** 每级环的“空气校验/清空”形状：实体环格换成 '-'（必须为空气），其余为 ' '（跳过）。 */
    public static final String[][][] RING_AIR = new String[RING_COUNT][][];
    /** checkPiece/buildPiece 用的偏移：{h, v, d}，控制器在环 piece 坐标中的虚拟下标（可为负）。 */
    public static final int[][] OFFSETS = new int[RING_COUNT][];

    static {
        for (int tier = 0; tier < RING_COUNT; tier++) {
            RING[tier] = buildRing(tier, false);
            RING_AIR[tier] = buildRing(tier, true);
            final int half = RADIUS[tier] + PADDING;
            // 深度轴：主结构按“C = F-->B”注册时把 Z 切片反转（见 MTAIC#reverseDepth），
            // 环 piece 同样反转，所以 d = pieceMaxZ - 控制器 Z = (CENTER_Z + half) - 38 = half - 18。
            OFFSETS[tier] = new int[] { 9 - CENTER_X[tier], 11 + half, half - 18 };
        }
    }

    private AICRingStructure() {}

    /** OpenGL stores basis vectors as columns. The model uses Y up and raw Z, opposite the structure's B/C axes. */
    static void writeTransform(ExtendedFacing facing, FloatBuffer matrix) {
        matrix.clear();
        putAxis(matrix, facing.getWorldOffset(new Vec3Impl(1, 0, 0)));
        putAxis(matrix, facing.getWorldOffset(new Vec3Impl(0, -1, 0)));
        putAxis(matrix, facing.getWorldOffset(new Vec3Impl(0, 0, -1)));
        matrix.put(0)
            .put(0)
            .put(0)
            .put(1);
        matrix.flip();
    }

    private static void putAxis(FloatBuffer matrix, Vec3Impl axis) {
        matrix.put(axis.get0())
            .put(axis.get1())
            .put(axis.get2())
            .put(0);
    }

    private static String[][] buildRing(int tier, boolean air) {
        final int radius = RADIUS[tier];
        final int half = radius + PADDING;
        final int size = half * 2 + 1;
        final int width = AXIAL_HALF * 2 + 1;
        final char[][][] grid = new char[size][size][width];
        for (int a = 0; a < size; a++) {
            for (int b = 0; b < size; b++) {
                for (int c = 0; c < width; c++) {
                    grid[a][b][c] = ' ';
                }
            }
        }

        // 主环带：高密度角度采样，保证圆环连续
        final int steps = (int) Math.ceil(2 * Math.PI * radius * 1.8D);
        for (int s = 0; s < steps; s++) {
            final double angle = 2 * Math.PI * s / steps;
            final int dy = (int) Math.round(radius * Math.sin(angle));
            final int dz = (int) Math.round(radius * Math.cos(angle));
            for (int dx = -AXIAL_HALF; dx <= AXIAL_HALF; dx++) {
                put(grid, half, dx, dy, dz, BAND[tier]);
            }
        }

        // 4 个线圈凸包（十字形） + 中心辉光
        for (int q = 0; q < 4; q++) {
            final double angle = Math.PI * 0.5D * q;
            final int baseY = (int) Math.round((radius + 2) * Math.sin(angle));
            final int baseZ = (int) Math.round((radius + 2) * Math.cos(angle));
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (Math.abs(dy) + Math.abs(dz) > 1) continue;
                    for (int dx = -AXIAL_HALF; dx <= AXIAL_HALF; dx++) {
                        put(grid, half, dx, baseY + dy, baseZ + dz, 'D');
                    }
                }
            }
            put(grid, half, 0, baseY, baseZ, 'E');
        }

        // 转成 raw 形状：[yIndex][zRow]，每行 X 方向 width 个字符
        final String[][] shape = new String[size][size];
        for (int yIndex = 0; yIndex < size; yIndex++) {
            final int dy = half - yIndex;
            final String[] rows = new String[size];
            for (int zRow = 0; zRow < size; zRow++) {
                final int dz = zRow - half;
                final StringBuilder row = new StringBuilder(width);
                for (int dx = -AXIAL_HALF; dx <= AXIAL_HALF; dx++) {
                    char c = grid[dy + half][dz + half][dx + AXIAL_HALF];
                    if (air && c != ' ') {
                        c = '-';
                    }
                    row.append(c);
                }
                rows[zRow] = row.toString();
            }
            shape[yIndex] = rows;
        }
        return shape;
    }

    private static void put(char[][][] grid, int half, int dx, int dy, int dz, char c) {
        final int a = dy + half;
        final int b = dz + half;
        final int cIdx = dx + AXIAL_HALF;
        if (a < 0 || a >= grid.length || b < 0 || b >= grid.length || cIdx < 0 || cIdx >= grid[0][0].length) return;
        grid[a][b][cIdx] = c;
    }
}
