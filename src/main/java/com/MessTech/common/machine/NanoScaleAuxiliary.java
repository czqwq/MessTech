package com.MessTech.common.machine;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;

/** Per-task coolant or water. Pattern buffers have no stable ID and can be reused as soon as they empty. */
final class NanoScaleAuxiliary {

    private final List<FluidStack> base;
    private final Balance[] balances;

    NanoScaleAuxiliary(List<FluidStack> base, float discount) {
        this.base = base;
        balances = new Balance[base.size()];
        for (int i = 0; i < balances.length; i++) balances[i] = new Balance(base.get(i).amount, discount);
    }

    /** One balance per fluid. Partial payments cannot be transferred between the two waters. */
    static final class Balance {

        private final int cost;
        private long reserved;

        Balance(int amount, float discount) {
            cost = (int) (amount * discount);
        }

        int deposit(int available, int duration) {
            long room = paymentsLeft(duration, 0) * cost - reserved;
            int taken = (int) Math.min(room, available);
            reserved += taken;
            return taken;
        }

        int due() {
            return (int) Math.max(0L, cost - reserved);
        }

        void paid() {
            reserved = Math.max(0L, reserved - cost);
        }

        void save(NBTTagCompound entry, int index) {
            entry.setLong("auxRemaining" + index, reserved);
        }

        void load(NBTTagCompound entry, int index, int duration, int progress) {
            long cap = paymentsLeft(duration, progress) * cost;
            reserved = Math.max(0, Math.min(cap, entry.getLong("auxRemaining" + index)));
        }
    }

    /** Payments occur before progress ticks 0, 20, 40, ... */
    static long paymentsLeft(int duration, int progress) {
        return (duration + 19L) / 20 - (progress + 19L) / 20;
    }

    /** Called once inside the recipe's input settlement, with only the selected buffer's live stacks. */
    void reserve(List<FluidStack> buffer, int duration) {
        for (int i = 0; i < balances.length; i++) {
            for (FluidStack input : buffer) {
                if (!input.isFluidEqual(base.get(i)) || input.amount <= 0) continue;
                input.amount -= balances[i].deposit(input.amount, duration);
            }
        }
    }

    /** Only external hatches can cover a shortfall after the pattern has been released. */
    List<FluidStack> due() {
        List<FluidStack> result = new ArrayList<>(balances.length);
        for (int i = 0; i < balances.length; i++) {
            int due = balances[i].due();
            if (due > 0) result.add(new FluidStack(base.get(i), due));
        }
        return result;
    }

    /** Defer until external ME settlement succeeds, so a failed payment can retry the same boundary. */
    void paid() {
        for (Balance balance : balances) balance.paid();
    }

    void save(NBTTagCompound entry) {
        if (base.size() == 2) {
            NBTTagList waters = new NBTTagList();
            for (FluidStack water : base) waters.appendTag(water.writeToNBT(new NBTTagCompound()));
            entry.setTag("opticalWaters", waters);
        }
        for (int i = 0; i < balances.length; i++) balances[i].save(entry, i);
    }

    void load(NBTTagCompound entry, int duration, int progress) {
        for (int i = 0; i < balances.length; i++) balances[i].load(entry, i, duration, progress);
    }
}
