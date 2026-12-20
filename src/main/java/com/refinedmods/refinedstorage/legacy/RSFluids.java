package com.refinedmods.refinedstorage.legacy;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidContainerItem;

/**
 * Single-container operations for grid, monitor and ghost filters. The caller commits both sides of the transfer.
 * Even Forge simulation hooks may mutate their arguments, so no live stack is passed to a container.
 */
public final class RSFluids {

    private RSFluids() {}

    private static ItemStack one(ItemStack stack) {
        ItemStack copy = stack.copy();
        copy.stackSize = 1;
        return copy;
    }

    private static boolean valid(ItemStack stack) {
        return stack != null && stack.getItem() != null && stack.stackSize > 0;
    }

    private static boolean valid(FluidStack fluid) {
        return fluid != null && fluid.getFluid() != null && fluid.amount > 0;
    }

    private static boolean sameContainer(ItemStack stack, ItemStack registered) {
        return registered != null && stack.isItemEqual(registered)
            && ItemStack.areItemStackTagsEqual(stack, registered);
    }

    // GT meta items implement the interface even for variants managed by FluidContainerRegistry.
    private static IFluidContainerItem tank(ItemStack stack) {
        if (!(stack.getItem() instanceof IFluidContainerItem)) return null;
        IFluidContainerItem container = (IFluidContainerItem) stack.getItem();
        return container.getCapacity(stack) > 0 ? container : null;
    }

    /** The content of one container, including a zero-count ghost, independently of the size of the input stack. */
    public static FluidStack contained(ItemStack stack) {
        try {
            return contentOf(stack);
        } catch (RuntimeException invalidContainer) {
            // Third-party tanks can reject invalid metadata or stale fluid tags from an older save.
            return null;
        }
    }

    private static FluidStack contentOf(ItemStack stack) {
        if (stack == null || stack.getItem() == null || stack.stackSize < 0) return null;
        ItemStack single = one(stack);
        IFluidContainerItem tank = tank(single);
        FluidStack fluid = tank == null ? FluidContainerRegistry.getFluidForFilledItem(single) : tank.getFluid(single);
        return valid(fluid) ? fluid.copy() : null;
    }

    /** Return the empty container only if the entire observed amount could be removed. */
    public static ItemStack empty(ItemStack stack) {
        if (!valid(stack)) return null;
        try {
            return drainOne(stack);
        } catch (RuntimeException invalidContainer) {
            return null;
        }
    }

    private static ItemStack drainOne(ItemStack stack) {
        FluidStack content = contentOf(stack);
        if (content == null) return null;
        ItemStack result = one(stack);
        IFluidContainerItem tank = tank(result);
        if (tank != null) {
            FluidStack drained = tank.drain(result, content.amount, true);
            if (!content.isFluidStackIdentical(drained)) return null;
        } else {
            result = FluidContainerRegistry.drainFluidContainer(result);
            if (!valid(result)) return null;
            // Forge uses a vanilla bucket as its no-container sentinel and ignores item NBT during lookup.
            // Never manufacture buckets from disposables or silently discard data on a customised filled item.
            if (result.isItemEqual(FluidContainerRegistry.EMPTY_BUCKET) || stack.hasTagCompound()) {
                ItemStack refilled = FluidContainerRegistry.fillFluidContainer(content, result);
                if (!sameContainer(stack, refilled)) return null;
            }
        }
        return valid(result) && result.stackSize == 1 && contentOf(result) == null ? result : null;
    }

    /**
     * Fill one empty container from the available amount. Use contained(result).amount for the actual debit:
     * variable-capacity tanks may accept less, and the registry has fluid-specific capacities.
     */
    public static ItemStack fill(ItemStack stack, FluidStack available) {
        if (!valid(stack)) return null;
        try {
            return fillOne(stack, available);
        } catch (RuntimeException invalidContainer) {
            return null;
        }
    }

    private static ItemStack fillOne(ItemStack stack, FluidStack available) {
        if (!valid(available) || contentOf(stack) != null) return null;
        ItemStack result = one(stack);
        IFluidContainerItem tank = tank(result);
        int filled;
        if (tank != null) {
            filled = tank.fill(result, available.copy(), true);
        } else {
            filled = FluidContainerRegistry.getContainerCapacity(available, result);
            result = FluidContainerRegistry.fillFluidContainer(available.copy(), result);
            if (!sameContainer(stack, FluidContainerRegistry.drainFluidContainer(result))) return null;
        }
        if (!valid(result) || result.stackSize != 1 || filled <= 0 || filled > available.amount) return null;
        // The static Forge lookup ignores fluid NBT. Refuse conversions that discard tags or report a false amount.
        FluidStack content = contentOf(result);
        return content != null && content.amount == filled && available.isFluidEqual(content) ? result : null;
    }
}
