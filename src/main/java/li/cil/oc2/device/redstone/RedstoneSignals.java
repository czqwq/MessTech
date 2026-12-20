/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.redstone;

import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.rpc.RpcSide;

/** Six local faces stored as four bits each, in the order used by OC2's REDSTN device. */
final class RedstoneSignals {

    static final int ALL = 0xFFFFFF;
    static final int FACES = 6;

    private static final RpcSide[] ABSOLUTE = { RpcSide.DOWN, RpcSide.UP, RpcSide.NORTH, RpcSide.SOUTH, RpcSide.WEST,
        RpcSide.EAST };

    private RedstoneSignals() {}

    static int level(int signals, int side) {
        return (signals >>> (side * 4)) & 15;
    }

    static int withLevel(int signals, int side, int value) {
        int shift = side * 4;
        int clamped = Math.max(0, Math.min(15, value));
        return (signals & ~(15 << shift)) | (clamped << shift);
    }

    static int merge(int before, int sidesMask, int packed) {
        if ((sidesMask & ~63) != 0 || (packed & ~ALL) != 0) {
            throw new IllegalArgumentException("Invalid redstone mask or levels");
        }
        int mask = 0;
        for (int i = 0; i < FACES; ++i) {
            if ((sidesMask & (1 << i)) != 0) mask |= 15 << (i * 4);
        }
        return (before & ~mask) | (packed & mask);
    }

    static int forReceiver(int signals, ForgeDirection front, int side) {
        if (side < 0 || side >= FACES) return 0;
        // Minecraft asks for power from the receiver's perspective. OC2 addresses the emitting face.
        return level(signals, ABSOLUTE[ForgeDirection.OPPOSITES[side]].toLocalIndex(front));
    }
}
