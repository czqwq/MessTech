/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.world;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidContainerItem;

/**
 * A single disposable item copy. Static Forge registry entries are indivisible and must round-trip exactly.
 * Dynamic containers must report the same fluid change as the committed NBT on the copy.
 */
final class FluidItems implements Fluids.Port {

    private ItemStack item;
    private final IFluidContainerItem dynamic;

    private FluidItems(ItemStack item, IFluidContainerItem dynamic) {
        this.item = item;
        this.dynamic = dynamic;
    }

    static FluidItems inspect(ItemStack stack) {
        if (Items.empty(stack)) return null;
        ItemStack single = stack.copy();
        single.stackSize = 1;
        if (FluidContainerRegistry.isContainer(single)) return new FluidItems(single, null);
        if (single.getItem() instanceof IFluidContainerItem dynamic && dynamic.getCapacity(single) > 0) {
            return new FluidItems(single, dynamic);
        }
        return null;
    }

    ItemStack result() {
        return item.copy();
    }

    int capacity() {
        if (dynamic != null) return Math.max(0, dynamic.getCapacity(item.copy()));
        // In 1.7 the one-argument form always reports zero on an empty bucket.
        return Math.max(
            0,
            FluidContainerRegistry
                .getContainerCapacity(new FluidStack(FluidRegistry.WATER, FluidContainerRegistry.BUCKET_VOLUME), item));
    }

    FluidStack contents() {
        FluidStack fluid = dynamic == null ? FluidContainerRegistry.getFluidForFilledItem(item)
            : dynamic.getFluid(item.copy());
        return Fluids.empty(fluid) ? null : fluid.copy();
    }

    @Override
    public Object identity() {
        return this;
    }

    @Override
    public FluidTankInfo info(int tank) {
        WorldDevices.check(tank, 1);
        return new FluidTankInfo(contents(), capacity());
    }

    @Override
    public FluidStack drain(int amount, FluidStack type, boolean execute) {
        if (amount <= 0) return null;
        FluidStack before = contents();
        if (before == null || type != null && !before.isFluidEqual(type)) return null;
        if (dynamic == null) {
            if (before.amount > amount) return null;
            ItemStack empty = FluidContainerRegistry.drainFluidContainer(item);
            // 1.7 represents a missing empty container with a dummy bucket. Do not materialize it.
            if (Items.empty(empty) || empty.stackSize != 1
                || !ItemStack.areItemStacksEqual(item, FluidContainerRegistry.fillFluidContainer(before, empty))) {
                return null;
            }
            if (execute) item = empty;
            return before;
        }
        ItemStack copy = item.copy();
        int limit = Math.min(before.amount, amount);
        FluidStack drained = dynamic.drain(copy, limit, execute);
        if (Fluids.empty(drained) || drained.amount > limit || !drained.isFluidEqual(before)) return null;
        if (execute) {
            if (!valid(copy, before, before.amount - drained.amount)) return null;
            item = copy;
        }
        return drained.copy();
    }

    @Override
    public int fill(FluidStack fluid, boolean execute) {
        if (Fluids.empty(fluid)) return 0;
        if (dynamic == null) {
            ItemStack filled = FluidContainerRegistry.fillFluidContainer(fluid, item);
            if (Items.empty(filled) || filled.stackSize != 1
                || !ItemStack.areItemStacksEqual(item, FluidContainerRegistry.drainFluidContainer(filled))) return 0;
            FluidStack stored = FluidContainerRegistry.getFluidForFilledItem(filled);
            if (Fluids.empty(stored) || stored.amount > fluid.amount || !stored.isFluidEqual(fluid)) return 0;
            if (execute) item = filled;
            return stored.amount;
        }
        FluidStack before = contents();
        if (before != null && !before.isFluidEqual(fluid)) return 0;
        int previous = before == null ? 0 : before.amount;
        int offer = Math.min(Math.max(0, capacity() - previous), fluid.amount);
        if (offer <= 0) return 0;
        ItemStack copy = item.copy();
        int filled = dynamic.fill(copy, new FluidStack(fluid, offer), execute);
        if (filled <= 0 || filled > offer) return 0;
        if (execute) {
            if (!valid(copy, fluid, previous + filled)) return 0;
            item = copy;
        }
        return filled;
    }

    private boolean valid(ItemStack copy, FluidStack type, int expected) {
        if (copy.getItem() != dynamic || copy.stackSize != 1 || expected > dynamic.getCapacity(copy)) return false;
        FluidStack after = dynamic.getFluid(copy);
        if (after == null) return expected == 0;
        return after.amount == expected && (expected == 0 || type.isFluidEqual(after));
    }
}
