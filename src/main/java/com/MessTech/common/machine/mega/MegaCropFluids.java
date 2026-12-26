package com.MessTech.common.machine.mega;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import com.gtnewhorizon.cropsnh.api.IPotencyData;

/** Plan on the live GT hatch references, including ME extraction snapshots. No drain before the output fits. */
final class MegaCropFluids {

    private final List<FluidStack> fluids;
    private final Map<FluidStack, Integer> reserved = new IdentityHashMap<>();

    MegaCropFluids(List<FluidStack> fluids) {
        this.fluids = fluids;
    }

    boolean litres(Fluid fluid, long required) {
        return fluid != null && reserve(required, fluid, null);
    }

    boolean potency(long required, Function<Fluid, IPotencyData> registry) {
        return reserve(required, null, registry);
    }

    /** Incomplete reservations, notably an optional fertilizer supply, cost nothing. */
    private boolean reserve(long required, Fluid exact, Function<Fluid, IPotencyData> registry) {
        if (required <= 0) return false;
        Map<FluidStack, Integer> trial = new IdentityHashMap<>();
        for (FluidStack fluid : fluids) {
            if (fluid == null || fluid.amount <= 0 || trial.containsKey(fluid)) continue;
            int units = 1;
            int potency = 1;
            if (registry != null) {
                IPotencyData data = registry.apply(fluid.getFluid());
                if (data == null) continue;
                units = data.getUnitsConsumedPerApplication();
                potency = data.getPotency();
                if (units <= 0 || potency <= 0) continue;
            } else if (fluid.getFluid() != exact) continue;

            int used = reserved.getOrDefault(fluid, 0);
            long applications = Math.min((fluid.amount - used) / units, 1 + (required - 1) / potency);
            if (applications <= 0) continue;
            trial.put(fluid, used + (int) applications * units);
            required -= applications * potency;
            if (required <= 0) {
                reserved.putAll(trial);
                return true;
            }
        }
        return false;
    }

    void commit() {
        reserved.forEach((fluid, amount) -> fluid.amount -= amount);
        reserved.clear();
    }
}
