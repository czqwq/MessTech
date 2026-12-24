/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.world;

import java.util.function.Consumer;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import li.cil.oc2.OC2;

/**
 * OC1 container operations. Stage fluid changes on single-item copies, then reserve every output slot
 * before extracting anything. An output that disappears during the commit goes into the transposer.
 */
final class ContainerTransfers {

    private final Consumer<ItemStack> items;
    private final Consumer<FluidStack> fluids;

    ContainerTransfers(Consumer<ItemStack> items, Consumer<FluidStack> fluids) {
        this.items = items;
        this.fluids = fluids;
    }

    /** Physical input/output indices. Input is mandatory. -1 chooses an output automatically. */
    static final class Container {

        private final Items.Inventory input;
        private final Items.Inventory output;
        private final int from;
        private final int into;
        private final ItemStack original;
        private final FluidItems container;
        private ItemStack held;
        private ItemStack result;
        private int reserved = Items.ANY;

        Container(Items.Inventory input, int sourceSlot, Items.Inventory output, int outputSlot) {
            if (sourceSlot < 0 || outputSlot < Items.ANY) throw new IllegalArgumentException("invalid container slot");
            this.input = input;
            this.output = output;
            this.from = input.visibleSlot(sourceSlot);
            this.into = output.visibleSlot(outputSlot);
            original = from < 0 ? null : input.snapshotForTransfer(from);
            container = FluidItems.inspect(original);
        }

        private boolean ready() {
            return container != null && into != Items.HIDDEN
                && ItemStack.areItemStacksEqual(Items.sized(original, 1), input.extract(from, 1, true));
        }

        private boolean from(Items.Inventory inventory, int slot) {
            return input.identity() == inventory.identity() && input.index(from) == inventory.index(slot);
        }

        private boolean reserve(Container other) {
            result = container.result();
            if (into >= 0) return reserve(into, other, false);
            if (input == output && original.stackSize == 1 && reserve(from, other, false)) return true;
            int size = Math.min(Items.MAX_PROBES, output.size());
            for (int pass = 0; pass <= 1; pass++) {
                for (int slot = 0; slot < size; slot++) {
                    if (reserve(slot, other, pass == 0)) return true;
                }
            }
            return false;
        }

        private boolean reserve(int slot, Container other, boolean mergeOnly) {
            ItemStack present = output.peek(slot);
            int occupied = 0;
            if (present != null) {
                if (Items.empty(present)) return false;
                occupied = present.stackSize;
                if (from(output, slot)) --occupied;
                if (other != null && other.from(output, slot)) --occupied;
                if (occupied < 0 || occupied > 0 && (!present.isStackable() || !Items.same(present, result))) {
                    return false;
                }
            }
            // Two containers may share their output inventory. Reserve capacity for both returned items.
            if (other != null && other.reserved >= 0
                && other.output.identity() == output.identity()
                && other.output.index(other.reserved) == output.index(slot)) {
                if (!result.isStackable() || !Items.same(other.result, result)) return false;
                if (occupied == Integer.MAX_VALUE) return false;
                ++occupied;
            }
            if (mergeOnly && occupied == 0 || occupied >= Math.min(output.limit(slot), result.getMaxStackSize())
                || !output.canReceive(slot, result)) return false;
            reserved = slot;
            return true;
        }

        private boolean take() {
            if (!ItemStack.areItemStacksEqual(original, input.peek(from))) return false;
            held = input.extract(from, 1, false);
            return ItemStack.areItemStacksEqual(held, Items.sized(original, 1));
        }

        private void finish(boolean committed, Consumer<ItemStack> overflow) {
            if (Items.empty(held)) return;
            if (!committed) {
                Items.restore(input, from, held, held.stackSize, overflow);
                return;
            }
            try {
                if (output.insert(reserved, result.copy(), false) == 1) return;
            } catch (RuntimeException error) {
                OC2.LOG.warn("Container output became unavailable during transfer", error);
            }
            overflow.accept(result);
        }
    }

    int fromTank(Fluids.Port tank, int sourceTank, Container target, int amount) {
        if (amount <= 0 || !target.ready()) return 0;
        FluidStack fluid = Fluids.plan(tank, target.container, amount, sourceTank);
        if (fluid == null || target.container.fill(fluid, true) != fluid.amount || !target.reserve(null)) return 0;
        boolean committed = false;
        try {
            if (!target.take()) return 0;
            FluidStack removed = tank.drain(fluid.amount, fluid.copy(), true);
            if (Fluids.empty(removed)) return 0;
            if (!fluid.isFluidStackIdentical(removed)) {
                Fluids.restore(tank, removed, removed.amount, fluids);
                return 0;
            }
            committed = true;
            return fluid.amount;
        } finally {
            target.finish(committed, items);
        }
    }

    int toTank(Container source, Fluids.Port tank, int amount) {
        if (amount <= 0 || !source.ready()) return 0;
        FluidStack fluid = Fluids.plan(source.container, tank, amount, -1);
        if (fluid == null || !fluid.isFluidStackIdentical(source.container.drain(fluid.amount, fluid, true))
            || !source.reserve(null)) return 0;
        boolean committed = false;
        try {
            if (!source.take()) return 0;
            int filled = Math.min(fluid.amount, tank.fill(fluid.copy(), true));
            if (filled <= 0) return 0;
            committed = true;
            // Do not refund a whole bucket after a handler has already accepted part of its contents.
            if (filled < fluid.amount) fluids.accept(Fluids.sized(fluid, fluid.amount - filled));
            return filled;
        } finally {
            source.finish(committed, items);
        }
    }

    int between(Container source, Container target, int amount) {
        if (amount <= 0 || !source.ready() || !target.ready() || source.from(target.input, target.from)) return 0;
        FluidStack fluid = Fluids.plan(source.container, target.container, amount, -1);
        if (fluid == null || !fluid.isFluidStackIdentical(source.container.drain(fluid.amount, fluid, true))
            || target.container.fill(fluid, true) != fluid.amount) return 0;
        // An explicitly requested slot wins over an automatic choice.
        Container first = source.into == Items.ANY && target.into >= 0 ? target : source;
        Container second = first == target ? source : target;
        if (!first.reserve(second) || !second.reserve(first)) return 0;
        boolean committed = false;
        try {
            committed = source.take() && target.take();
            return committed ? fluid.amount : 0;
        } finally {
            try {
                source.finish(committed, items);
            } finally {
                target.finish(committed, items);
            }
        }
    }
}
