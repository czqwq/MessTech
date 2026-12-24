/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.util;

import javax.annotation.Nullable;

import net.minecraft.entity.Entity;
import net.minecraft.util.MathHelper;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.MachineHost;

/**
 * A more restrictive version of {@link Side}, intended for robot operation APIs.
 */
public enum RobotOperationSide {

    FRONT(ForgeDirection.SOUTH),
    front(FRONT),
    f(FRONT),

    UP(ForgeDirection.UP),
    up(UP),
    u(UP),

    DOWN(ForgeDirection.DOWN),
    down(DOWN),
    d(DOWN),;

    private static final RobotOperationSide[] BY_INDEX = { FRONT, UP, DOWN };

    private static final ForgeDirection[] YAW = { ForgeDirection.SOUTH, ForgeDirection.WEST, ForgeDirection.NORTH,
        ForgeDirection.EAST };
    private final ForgeDirection direction;

    RobotOperationSide(final ForgeDirection direction) {
        this.direction = direction;
    }

    RobotOperationSide(final RobotOperationSide parent) {
        this(parent.direction);
    }

    /**
     * Gets the world-space direction for the specified side relative to the specified entity.
     *
     * @param entity the entity to which the side is relative.
     * @param side   the side to convert to a world-space direction.
     * @return a world-space direction.
     */
    public static ForgeDirection toGlobal(final Entity entity, @Nullable final RobotOperationSide side) {
        ForgeDirection direction = side == null ? RobotOperationSide.FRONT.direction : side.direction;
        if (direction != ForgeDirection.SOUTH) return direction;
        if (entity instanceof MachineHost host) return host.facing();
        return YAW[MathHelper.floor_double(entity.rotationYaw * 4D / 360D + 0.5D) & 3];
    }

    /**
     * Gets a direction by raw index.
     *
     * @param index the index of the direction.
     * @return the direction.
     * @throws IllegalArgumentException if the index is out of bounds.
     */
    public static RobotOperationSide byIndex(final int index) {
        if (index < 0 || index >= BY_INDEX.length) {
            throw new IllegalArgumentException(
                "Side index [" + index + "] is outside [0, " + (BY_INDEX.length - 1) + "].");
        }
        return BY_INDEX[index];
    }
}
