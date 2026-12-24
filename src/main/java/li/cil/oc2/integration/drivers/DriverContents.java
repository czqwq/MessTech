/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.drivers;

import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import net.minecraft.nbt.NBTTagCompound;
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

    // OC's compound type hash only covers environment classes. Several GT machines and different arrangements
    // of AE2 parts have exactly the same classes. Store their kinds with the pending address on a bus suspend.
    default String signature() {
        return "";
    }

    default void save(NBTTagCompound tag) {
        tag.setString("contents", signature());
    }

    default boolean matches(NBTTagCompound tag) {
        // Existing worlds may have saved the driver's type and coordinates only.
        return !tag.hasKey("contents") || tag.hasKey("contents", 8) && signature().equals(tag.getString("contents"));
    }

    static DriverContents capture(TileEntity tile) {
        if (tile == null) return STATIC;
        if (Loader.isModLoaded("gregtech")) {
            DriverContents meta = GregTech.capture(tile);
            if (meta != STATIC) return meta;
        }
        return Loader.isModLoaded("appliedenergistics2") ? AppliedEnergistics.capture(tile) : STATIC;
    }

    static DriverContents metaTile(Supplier<?> read, IntSupplier id) {
        Object captured = read.get();
        int meta = id.getAsInt();
        return new DriverContents() {

            @Override
            public boolean current() {
                return id.getAsInt() == meta && read.get() == captured;
            }

            @Override
            public String signature() {
                return "gt/" + meta;
            }
        };
    }

    static DriverContents parts(Function<ForgeDirection, ?> read) {
        Object[] captured = new Object[ForgeDirection.VALID_DIRECTIONS.length];
        StringBuilder types = new StringBuilder("ae2");
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            Object part = read.apply(side);
            captured[side.ordinal()] = part;
            types.append('/');
            if (part != null) types.append(
                part.getClass()
                    .getName());
        }
        String signature = types.toString();
        return new DriverContents() {

            @Override
            public boolean current() {
                for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                    if (read.apply(side) != captured[side.ordinal()]) return false;
                }
                return true;
            }

            @Override
            public String signature() {
                return signature;
            }
        };
    }

    // Load these classes only when the corresponding mod is present.
    final class GregTech {

        private GregTech() {}

        static DriverContents capture(TileEntity tile) {
            return tile instanceof IGregTechTileEntity gt ? metaTile(gt::getMetaTileEntity, gt::getMetaTileID) : STATIC;
        }
    }

    final class AppliedEnergistics {

        private AppliedEnergistics() {}

        static DriverContents capture(TileEntity tile) {
            return tile instanceof IPartHost host ? parts(host::getPart) : STATIC;
        }
    }
}
