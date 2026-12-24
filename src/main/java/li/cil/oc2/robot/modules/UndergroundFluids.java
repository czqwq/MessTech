/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

import net.minecraft.world.World;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.util.GTChunkAssociatedData;
import gregtech.common.UndergroundOil;

/**
 * GT5U 5.09.54.264/265 only. Even undergroundOilReadInformation sets the amount to zero at or below DIVIDER.
 * The public pristine amount ignores past extraction. Read the live GT record without calling either operation.
 */
final class UndergroundFluids {

    private UndergroundFluids() {}

    static Map<String, Object> read(World world, int chunkX, int chunkZ) throws ReflectiveOperationException {
        Object record = Access.STORAGE.get(world, chunkX, chunkZ);
        Fluid fluid = (Fluid) Access.FLUID.invoke(record);
        if (fluid == null) return null;
        int quantity = output((int) Access.AMOUNT.invoke(record));
        String type = new FluidStack(fluid, quantity).getLocalizedName();
        return Map.of("type", type, "quantity", quantity);
    }

    static int output(int remaining) {
        return remaining <= UndergroundOil.DIVIDER ? 0 : remaining / UndergroundOil.DIVIDER;
    }

    private static final class Access {

        static final GTChunkAssociatedData<?> STORAGE;
        static final Method FLUID;
        static final Method AMOUNT;

        static {
            try {
                Field storage = UndergroundOil.class.getDeclaredField("STORAGE");
                storage.setAccessible(true);
                STORAGE = (GTChunkAssociatedData<?>) storage.get(null);
                Class<?> data = Class.forName(UndergroundOil.class.getName() + "$ChunkData");
                FLUID = data.getMethod("getFluid");
                AMOUNT = data.getMethod("getAmount");
                FLUID.setAccessible(true);
                AMOUNT.setAccessible(true);
            } catch (ReflectiveOperationException unavailable) {
                throw new ExceptionInInitializerError(unavailable);
            }
        }
    }
}
