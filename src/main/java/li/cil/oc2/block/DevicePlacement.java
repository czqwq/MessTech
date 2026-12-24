/* SPDX-License-Identifier: MIT */

package li.cil.oc2.block;

import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.bus.BusCable;

/** Place the final metadata before Forge notifies neighbors. No mutable placement state on the singleton block. */
public final class DevicePlacement {

    private static final ForgeDirection[] TOWARDS_PLAYER = { ForgeDirection.NORTH, ForgeDirection.EAST,
        ForgeDirection.SOUTH, ForgeDirection.WEST };

    private DevicePlacement() {}

    public static int metadata(String kind, World world, int x, int y, int z, int side, float hitX, float hitY,
        float hitZ, float yaw, float pitch) {
        ForgeDirection clicked = ForgeDirection.getOrientation(side);
        boolean attached = "network_connector".equals(kind);
        if ("flash_drive".equals(kind) && clicked != ForgeDirection.UNKNOWN) {
            int bx = x - clicked.offsetX, by = y - clicked.offsetY, bz = z - clicked.offsetZ;
            attached = world.blockExists(bx, by, bz) && world.getTileEntity(bx, by, bz) instanceof DeviceTile tile
                && "bus_cable".equals(tile.kind())
                && (BusCable.interfaces(tile) & clicked.flag) != 0;
        }
        return orient(kind, clicked, hitX, hitY, hitZ, yaw, pitch, attached);
    }

    static int orient(String kind, ForgeDirection clicked, float hitX, float hitY, float hitZ, float yaw, float pitch,
        boolean attached) {
        ForgeDirection facing = horizontal(yaw);
        if (clicked == ForgeDirection.UNKNOWN) return facing.ordinal();
        if (attached) {
            ForgeDirection top = clicked == ForgeDirection.DOWN ? facing : facing.getOpposite();
            return DeviceOrientation.encode(kind, clicked, top);
        }
        if ("projector".equals(kind)) {
            // Choose the closest axis to the player's look vector. A ceiling mount flips a horizontal projector.
            double angle = Math.toRadians(yaw);
            double elevation = Math.toRadians(pitch);
            double longest = Math.max(Math.abs(Math.cos(angle)), Math.abs(Math.sin(angle)));
            if (Math.abs(Math.sin(elevation)) > longest * Math.cos(elevation)) {
                return pitch > 0 ? DeviceOrientation.encode(kind, ForgeDirection.UP, facing)
                    : DeviceOrientation.encode(kind, ForgeDirection.DOWN, facing.getOpposite());
            }
            return DeviceOrientation
                .encode(kind, facing, clicked == ForgeDirection.DOWN ? ForgeDirection.DOWN : ForgeDirection.UP);
        }
        if ("terminal".equals(kind) || "flash_drive".equals(kind)) {
            // Free placement on a wall uses the nearest edge of the clicked face.
            if (clicked.offsetY != 0) return facing.ordinal();
            ForgeDirection right = clicked.getRotation(ForgeDirection.DOWN);
            double lateral = (fraction(hitX) - .5) * right.offsetX + (fraction(hitZ) - .5) * right.offsetZ;
            double vertical = fraction(hitY) - .5;
            if (Math.abs(lateral) >= Math.abs(vertical)) return (lateral < 0 ? right : right.getOpposite()).ordinal();
            return DeviceOrientation.encode(kind, vertical > 0 ? ForgeDirection.DOWN : ForgeDirection.UP, clicked);
        }
        return switch (kind) {
            case "bus_cable", "transposer", "creative_energy" -> ForgeDirection.NORTH.ordinal();
            default -> facing.ordinal();
        };
    }

    static ForgeDirection horizontal(float yaw) {
        return TOWARDS_PLAYER[(int) Math.floor(yaw / 90.0 + .5) & 3];
    }

    private static double fraction(float n) {
        return n - Math.floor(n);
    }
}
