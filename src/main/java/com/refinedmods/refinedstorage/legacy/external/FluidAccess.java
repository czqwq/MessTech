package com.refinedmods.refinedstorage.legacy.external;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidHandler;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** Forge uses mB and signed int operations, while the RS index and batch quantities use longs. */
final class FluidAccess {

    private final IFluidHandler handler;
    private final ForgeDirection side;

    FluidAccess(IFluidHandler handler, ForgeDirection side) {
        this.handler = handler;
        this.side = side;
    }

    private int simulate(RSKey key, int amount, boolean insert) {
        if (amount <= 0) return 0;
        FluidStack request = key.fluid(amount);
        if (request == null) return 0;
        // GT's CommonMetaTileEntity probes canFill/canDrain with an untagged 1 mB stack. Its sided
        // fill/drain methods check the cover and I/O locks themselves and accept the exact tagged stack.
        boolean exactProbe = request.tag != null && handler instanceof IGregTechTileEntity;
        if (insert) {
            if (!exactProbe && !handler.canFill(side, request.getFluid())) return 0;
            return Math.max(0, Math.min(amount, handler.fill(side, request, false)));
        }
        if (!exactProbe && !handler.canDrain(side, request.getFluid())) return 0;
        FluidStack drained = handler.drain(side, request, false);
        return key.sameFluid(drained) ? Math.max(0, Math.min(amount, drained.amount)) : 0;
    }

    private boolean claimed(RSKey key, int amount, boolean insert, List<FluidAccess> preferred) {
        // Forge exposes no stable tank identifier. Never count the same connected handler's fluid twice.
        for (FluidAccess other : preferred) {
            if (other.simulate(key, amount, insert) > 0) return true;
        }
        return false;
    }

    boolean exposed() {
        FluidTankInfo[] tanks = handler.getTankInfo(side);
        if (tanks == null) return false;
        for (FluidTankInfo tank : tanks) {
            if (tank != null && tank.capacity > 0) return true;
        }
        return false;
    }

    long count(RSKey key, boolean fuzzy) {
        FluidTankInfo[] tanks = handler.getTankInfo(side);
        if (tanks == null) return 0;
        long total = 0;
        for (FluidTankInfo tank : tanks) {
            if (tank == null || tank.fluid == null || tank.fluid.amount <= 0) continue;
            if (key == null) return 1;
            if (fuzzy ? key.matches(RSKey.of(tank.fluid), true) : key.sameFluid(tank.fluid)) total += tank.fluid.amount;
        }
        return total;
    }

    void scan(Map<RSKey, Long> totals, List<FluidAccess> preferred) {
        FluidTankInfo[] tanks = handler.getTankInfo(side);
        if (tanks == null || tanks.length == 0) return;
        Map<RSKey, Long> reported = new LinkedHashMap<>();
        for (FluidTankInfo tank : tanks) {
            if (tank == null || tank.fluid == null || tank.fluid.amount <= 0) continue;
            RSKey key = RSKey.of(tank.fluid);
            if (key != null) reported.merge(key, (long) tank.fluid.amount, Long::sum);
        }
        // A handler may expose separate input and output tanks containing the same tagged fluid.
        // Only the amount that can actually be drained may enter the searchable index.
        for (Map.Entry<RSKey, Long> entry : reported.entrySet()) {
            RSKey key = entry.getKey();
            int amount = (int) Math.min(Integer.MAX_VALUE, entry.getValue());
            int available = simulate(key, amount, false);
            if (available == 0 || claimed(key, amount, false, preferred)) continue;
            // A successful MAX_VALUE probe cannot prove that the remaining tanks are drainable.
            totals.put(key, (long) available);
        }
    }

    long transfer(RSKey key, long amount, boolean insert, boolean execute, List<FluidAccess> preferred) {
        if (amount <= 0) return 0;
        int max = (int) Math.min(Integer.MAX_VALUE, amount);
        if (claimed(key, max, insert, preferred)) return 0;
        int accepted = simulate(key, max, insert);
        if (accepted <= 0 || !execute) return accepted;
        if (insert) return Math.max(0, Math.min(accepted, handler.fill(side, key.fluid(accepted), true)));
        FluidStack drained = handler.drain(side, key.fluid(accepted), true);
        if (drained == null || drained.amount <= 0) return 0;
        int moved = key.sameFluid(drained) ? Math.min(accepted, drained.amount) : 0;
        if (drained.amount > moved) {
            // Never credit the requested fluid when a broken handler actually drained something else.
            int surplus = drained.amount - moved;
            try {
                int restored = handler.fill(side, new FluidStack(drained, surplus), true);
                if (restored != surplus) {
                    RefinedStorage.LOG
                        .warn("Unexpected drain from {}. Returned {} of {} mB", handler.getClass(), restored, surplus);
                }
            } catch (RuntimeException ex) {
                RefinedStorage.LOG.warn("Error returning {} excess mB to {}", surplus, handler.getClass(), ex);
            }
        }
        return moved;
    }

    /**
     * Forge has no multi-fluid transaction. Test each exact fluid, then reserve the advertised headroom without
     * assigning the same empty tank to two types. The autocrafter retains any unaccepted remainder at execution.
     */
    boolean canInsertAll(Map<RSKey, Long> fluids) {
        for (Map.Entry<RSKey, Long> entry : fluids.entrySet()) {
            long amount = entry.getValue();
            if (amount > Integer.MAX_VALUE || simulate(entry.getKey(), (int) amount, true) < amount) return false;
        }
        if (fluids.size() <= 1) return true;
        FluidTankInfo[] tanks = handler.getTankInfo(side);
        if (tanks == null) return false;
        Map<RSKey, Long> needed = new HashMap<>(fluids);
        List<Integer> empty = new ArrayList<>();
        for (FluidTankInfo tank : tanks) {
            if (tank == null || tank.capacity <= 0) continue;
            if (tank.fluid == null || tank.fluid.amount <= 0) {
                empty.add(tank.capacity);
            } else {
                int room = Math.max(0, tank.capacity - tank.fluid.amount);
                needed.computeIfPresent(RSKey.of(tank.fluid), (key, n) -> Math.max(0L, n - room));
            }
        }
        return reserveEmptyTanks(empty, new ArrayList<>(needed.values()));
    }

    static boolean reserveEmptyTanks(List<Integer> empty, List<Long> needed) {
        Collections.sort(empty);
        // Claim exact fits before splitting a larger request. For example, 6B + 4B fits in 3B + 3B + 4B.
        for (int i = needed.size() - 1; i >= 0; i--) {
            long amount = needed.get(i);
            if (amount <= 0) {
                needed.remove(i);
            } else {
                if (amount > Integer.MAX_VALUE) return false;
                int index = Collections.binarySearch(empty, (int) amount);
                if (index >= 0) {
                    empty.remove(index);
                    needed.remove(i);
                }
            }
        }
        if (needed.size() > empty.size()) return false;
        needed.sort(Collections.reverseOrder());
        for (long amount : needed) {
            while (amount > 0) {
                if (empty.isEmpty()) return false;
                int index = Collections.binarySearch(empty, (int) amount);
                if (index < 0) index = Math.min(empty.size() - 1, -index - 1);
                amount -= empty.remove(index);
            }
        }
        return true;
    }
}
