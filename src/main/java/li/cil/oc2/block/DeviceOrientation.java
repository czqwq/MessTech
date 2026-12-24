/* SPDX-License-Identifier: MIT */

package li.cil.oc2.block;

import net.minecraftforge.common.util.ForgeDirection;

/**
 * The old six ForgeDirection metadata values keep their original meaning. Use the remaining ten
 * values for the three additional rolls on each vertical face and four upside-down wall mounts.
 * The local model looks north, with its top towards UP and its right towards EAST. Rotate around
 * negative X first, then negative Y, just as in the OC2 block states.
 */
public final class DeviceOrientation {

    private static final ForgeDirection[] CLOCKWISE = { ForgeDirection.NORTH, ForgeDirection.EAST, ForgeDirection.SOUTH,
        ForgeDirection.WEST };

    private DeviceOrientation() {}

    private static boolean vertical(String kind) {
        return switch (kind) {
            case "network_connector", "terminal", "flash_drive", "projector" -> true;
            default -> false;
        };
    }

    private static boolean invertible(String kind) {
        return vertical(kind) && !"network_connector".equals(kind);
    }

    public static ForgeDirection facing(String kind, int meta) {
        if (meta >= 2 && meta <= 5) return ForgeDirection.getOrientation(meta);
        if (meta < 0 || meta > 15 || !vertical(kind)) return ForgeDirection.NORTH;
        if (meta < 2) return ForgeDirection.getOrientation(meta);
        if (meta <= 8) return ForgeDirection.DOWN;
        if (meta <= 11) return ForgeDirection.UP;
        return invertible(kind) ? ForgeDirection.getOrientation(meta - 10) : ForgeDirection.NORTH;
    }

    public static ForgeDirection up(String kind, int meta) {
        return switch (facing(kind, meta)) {
            case DOWN -> CLOCKWISE[meta == 0 ? 0 : meta - 5];
            case UP -> CLOCKWISE[meta == 1 ? 2 : (meta - 6) & 3];
            default -> inverted(kind, meta) ? ForgeDirection.DOWN : ForgeDirection.UP;
        };
    }

    public static ForgeDirection right(String kind, int meta) {
        return facing(kind, meta).getRotation(up(kind, meta));
    }

    private static boolean inverted(String kind, int meta) {
        return meta >= 12 && meta <= 15 && invertible(kind);
    }

    public static int encode(String kind, ForgeDirection front, ForgeDirection up) {
        if (front == ForgeDirection.UNKNOWN) return ForgeDirection.NORTH.ordinal();
        if (front.offsetY == 0) {
            return front.ordinal() + (up == ForgeDirection.DOWN && invertible(kind) ? 10 : 0);
        }
        if (!vertical(kind)) return ForgeDirection.NORTH.ordinal();
        if (up == ForgeDirection.UNKNOWN || up.offsetY != 0) return front.ordinal();
        int turns = quarterTurns(front == ForgeDirection.UP ? up.getOpposite() : up);
        if (turns == 0) return front.ordinal();
        return (front == ForgeDirection.DOWN ? 5 : 8) + turns;
    }

    public static int rotationX(String kind, int meta) {
        return switch (facing(kind, meta)) {
            case DOWN -> 90;
            case UP -> 270;
            default -> inverted(kind, meta) ? 180 : 0;
        };
    }

    public static int rotationY(String kind, int meta) {
        ForgeDirection front = facing(kind, meta);
        ForgeDirection heading = switch (front) {
            case DOWN -> up(kind, meta);
            case UP -> up(kind, meta).getOpposite();
            default -> inverted(kind, meta) ? front.getOpposite() : front;
        };
        return quarterTurns(heading) * 90;
    }

    private static int quarterTurns(ForgeDirection heading) {
        return switch (heading) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
    }
}
