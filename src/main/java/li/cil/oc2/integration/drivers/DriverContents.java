/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.drivers;

import java.util.function.Function;
import java.util.function.Supplier;

import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import appeng.api.parts.IPartHost;
import cpw.mods.fml.common.Loader;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * GT drivers can retain a particular meta tile, and OC's AE interface terminal driver retains a part. Replacing
 * either can leave the very same host tile and the very same driver class in the world. Check the objects the
 * driver captured, so an address or an outstanding AE userdata cannot keep acting on a removed device.
 */
@FunctionalInterface
interface DriverContents {

    DriverContents STATIC = () -> true;

    boolean current();

    static DriverContents capture(TileEntity tile) {
        if (tile == null) return STATIC;
        if (Loader.isModLoaded("gregtech")) {
            DriverContents meta = GregTech.capture(tile);
            if (meta != STATIC) return meta;
        }
        return Loader.isModLoaded("appliedenergistics2") ? AppliedEnergistics.capture(tile) : STATIC;
    }

    static DriverContents metaTile(Supplier<?> read) {
        Object captured = read.get();
        return () -> read.get() == captured;
    }

    static DriverContents parts(Function<ForgeDirection, ?> read) {
        Object[] captured = new Object[ForgeDirection.VALID_DIRECTIONS.length];
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) captured[side.ordinal()] = read.apply(side);
        return () -> {
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                if (read.apply(side) != captured[side.ordinal()]) return false;
            }
            return true;
        };
    }

    // Load these classes only when the corresponding mod is present.
    final class GregTech {

        private GregTech() {}

        static DriverContents capture(TileEntity tile) {
            return tile instanceof IGregTechTileEntity gt ? metaTile(gt::getMetaTileEntity) : STATIC;
        }
    }

    final class AppliedEnergistics {

        private AppliedEnergistics() {}

        static DriverContents capture(TileEntity tile) {
            return tile instanceof IPartHost host ? parts(host::getPart) : STATIC;
        }
    }
}
