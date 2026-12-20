/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.util.Locale;

import net.minecraftforge.common.util.ForgeDirection;

/**
 * OC2 side indices are relative to the face of the device. Cardinal names always denote world directions.
 * The unrotated device faces south, so an observer looking at its front sees west on their left.
 */
public enum RpcSide {

    DOWN(ForgeDirection.DOWN),
    UP(ForgeDirection.UP),
    BACK(ForgeDirection.NORTH),
    FRONT(ForgeDirection.SOUTH),
    LEFT(ForgeDirection.WEST),
    RIGHT(ForgeDirection.EAST),
    NORTH(ForgeDirection.NORTH),
    SOUTH(ForgeDirection.SOUTH),
    WEST(ForgeDirection.WEST),
    EAST(ForgeDirection.EAST);

    private static final RpcSide[] SIDES = values();
    private final ForgeDirection direction;

    RpcSide(ForgeDirection direction) {
        this.direction = direction;
    }

    public static RpcSide byIndex(int index) {
        if (index < 0 || index >= 6) throw new IllegalArgumentException("side index must be in [0,5]");
        return SIDES[index];
    }

    public static RpcSide byName(String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        if (upper.length() == 1) {
            for (RpcSide side : SIDES) {
                if (side.name()
                    .startsWith(upper)) return side;
            }
        }
        return valueOf(upper);
    }

    public ForgeDirection getDirection() {
        return direction;
    }

    public boolean isRelative() {
        return this == BACK || this == FRONT || this == LEFT || this == RIGHT;
    }

    public ForgeDirection toGlobal(ForgeDirection front) {
        if (front == null || front.offsetY != 0 || front == ForgeDirection.UNKNOWN) return direction;
        return switch (this) {
            case FRONT -> front;
            case BACK -> front.getOpposite();
            case LEFT -> front.getRotation(ForgeDirection.UP);
            case RIGHT -> front.getRotation(ForgeDirection.DOWN);
            default -> direction;
        };
    }

    public int toLocalIndex(ForgeDirection front) {
        if (isRelative() || direction.offsetY != 0) return direction.ordinal();
        for (int index = 2; index < 6; index++) {
            if (SIDES[index].toGlobal(front) == direction) return index;
        }
        throw new IllegalArgumentException("invalid direction");
    }
}
