package com.MessTech.common.machine.omega;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntPredicate;

import javax.annotation.Nullable;

import net.minecraft.item.ItemStack;

import appeng.api.networking.IGrid;
import appeng.me.GridAccessException;
import appeng.me.helpers.IGridProxyable;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;

/** Recognises the optional Programmable Hatches stocking input and its three controller-facing mirrors. */
public enum OmegaStockingHatches {

    NONE,
    DISTINCT,
    DUPLICATE;

    static final String PH = "reobf.proghatches.gt.metatileentity.";
    private static final String STOCKING = PH + "StockingDualInputHatchME";
    private static final String DUAL = PH + "DualInputHatchSlave";
    static final String BUS = PH + "DualInputHatchSlaveBus";
    static final String HATCH = PH + "DualInputHatchSlaveHatch";

    // Resolve only the mirror classes actually installed. The linked master can change between checks.
    private static final ClassValue<Method> GET_MASTER = new ClassValue<>() {

        @Override
        protected Method computeValue(Class<?> type) {
            try {
                return type.getMethod("getMaster");
            } catch (NoSuchMethodException | LinkageError | SecurityException ignored) {
                return null;
            }
        }
    };

    /**
     * Each mirror forwards endRecipeProcessing to its host. A second call would extract the same delta again,
     * even if only one worker consumed anything. Different stocking hatches on the same grid remain distinct.
     */
    public static OmegaStockingHatches inspect(Iterable<?>... groups) {
        return inspectOwners(OmegaStockingHatches::stockingMaster, groups);
    }

    static OmegaStockingHatches inspectOwners(Function<Object, ?> owner, Iterable<?>... groups) {
        Set<Object> seen = null;
        for (Iterable<?> group : groups) {
            for (Object hatch : group) {
                Object master = owner.apply(hatch);
                if (master == null) continue;
                if (seen == null) seen = Collections.newSetFromMap(new IdentityHashMap<>());
                if (!seen.add(master)) return DUPLICATE;
            }
        }
        return seen == null ? NONE : DISTINCT;
    }

    public static boolean isStocking(Object hatch) {
        return stockingMaster(hatch) != null;
    }

    /**
     * A PH mark simulates the entire available ME balance. Repeated marks are the same stock, unlike two
     * physical stacks in a pattern. PH puts full int stacks before any remainder, and the first stack alone
     * covers even the largest Beam Crafter ingredient at 4,096 parallels.
     */
    public static <T> T[] distinctStock(T[] stacks, Function<T, ?> resource) {
        if (stacks == null || stacks.length < 2) return stacks;
        Set<Object> seen = new HashSet<>();
        T[] unique = Arrays.copyOf(stacks, stacks.length);
        int size = 0;
        for (T stack : stacks) {
            if (stack != null && seen.add(resource.apply(stack))) unique[size++] = stack;
        }
        return size == stacks.length ? stacks : Arrays.copyOf(unique, size);
    }

    /**
     * Only a successful match changes the simulated inventory. Close its GT window before attempting another
     * idle worker, even if the successful match used an ordinary ME input. GT settles the last window itself.
     */
    public boolean matchWorkers(int[] order, IntPredicate idle, IntPredicate match, BooleanSupplier refresh) {
        if (this == DUPLICATE) return false;
        boolean pending = false;
        for (int index : order) {
            if (!idle.test(index)) continue;
            if (pending && !refresh.getAsBoolean()) return false;
            pending = match.test(index) && this == DISTINCT;
        }
        return true;
    }

    /** Item-only and fluid-only mirrors also participate in GT's ordinary ME inventory groups. */
    @Nullable
    public static IGrid stockingGrid(Object hatch) {
        if (!(stockingMaster(hatch) instanceof IGridProxyable host)) return null;
        try {
            var proxy = host.getProxy();
            return proxy == null ? null : proxy.getGrid();
        } catch (GridAccessException ignored) {
            return null;
        }
    }

    /** The bus mirror appends its master's local circuit by reference after all simulated ME stacks. */
    @Nullable
    public static ItemStack localCircuit(Object hatch) {
        if (hatch == null || !BUS.equals(
            hatch.getClass()
                .getName()))
            return null;
        MTEHatchInputBus master = stockingMaster(hatch);
        return master == null ? null : master.getStackInSlot(master.getCircuitSlot());
    }

    @Nullable
    private static MTEHatchInputBus stockingMaster(Object hatch) {
        if (!(hatch instanceof MetaTileEntity tile)) return null;
        String type = tile.getClass()
            .getName();
        if (!BUS.equals(type) && !HATCH.equals(type) && !DUAL.equals(type) && !STOCKING.equals(type)) return null;
        if (!tile.isValid()) return null;
        Object owner = tile;
        if (!STOCKING.equals(type)) {
            Method getter = GET_MASTER.get(tile.getClass());
            if (getter == null) return null;
            try {
                owner = getter.invoke(tile);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
                return null;
            }
        }
        return owner instanceof MTEHatchInputBus bus && STOCKING.equals(
            bus.getClass()
                .getName()) ? bus : null;
    }
}
