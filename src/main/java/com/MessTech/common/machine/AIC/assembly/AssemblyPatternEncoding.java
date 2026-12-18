package com.MessTech.common.machine.AIC.assembly;

import java.util.HashSet;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.MessTech.common.items.MTItemAssemblyPattern;

import appeng.api.AEApi;
import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEStack;

/** Box-style one-based output selectors, retaining AE's long item and fluid amounts. */
public final class AssemblyPatternEncoding {

    private AssemblyPatternEncoding() {}

    public static boolean isPattern(ItemStack stack) {
        return stack != null && (stack.getItem() instanceof ICraftingPatternItem || AEApi.instance()
            .definitions()
            .materials()
            .blankPattern()
            .isSameAs(stack));
    }

    public static AssemblyResources select(AssemblyResources outputs, String items, String fluids) {
        var stacks = outputs.stacks();
        int fluidCount = (int) stacks.stream()
            .filter(IAEFluidStack.class::isInstance)
            .count();
        Set<Integer> itemIndexes = indexes(items, stacks.size() - fluidCount);
        Set<Integer> fluidIndexes = indexes(fluids, fluidCount);
        AssemblyResources selected = new AssemblyResources();
        int itemIndex = 0;
        int fluidIndex = 0;
        for (IAEStack<?> stack : stacks) {
            boolean include = stack instanceof IAEFluidStack ? fluidIndexes.contains(++fluidIndex)
                : itemIndexes.contains(++itemIndex);
            if (include) selected.add(stack, stack.getStackSize());
        }
        if (selected.isEmpty()) throw new IllegalArgumentException("empty outputs");
        return selected;
    }

    private static Set<Integer> indexes(String value, int size) {
        String text = value.trim();
        Set<Integer> result = new HashSet<>();
        if (text.isEmpty()) {
            for (int i = 1; i <= size; i++) result.add(i);
            return result;
        }
        if (text.equals("0")) return result;
        if (!text.matches("[0-9,\\- ]{1,256}")) throw new IllegalArgumentException("selector");
        for (String part : text.split(",", -1)) {
            String[] range = part.trim()
                .split("-", -1);
            if (range.length > 2) throw new IllegalArgumentException("range");
            int start = Integer.parseInt(range[0].trim());
            int end = range.length == 2 ? Integer.parseInt(range[1].trim()) : start;
            if (start < 1 || end < start || end > size) throw new IllegalArgumentException("index");
            for (int i = start; i <= end; i++)
                if (!result.add(i)) throw new IllegalArgumentException("duplicate index");
        }
        return result;
    }

    public static ItemStack encode(AssemblyWorkflow workflow, String items, String fluids) {
        var compiled = workflow.compile();
        if (compiled.inputs()
            .isEmpty()) throw new IllegalArgumentException("empty inputs");
        AssemblyResources selected = select(compiled.outputs(), items, fluids);
        NBTTagCompound identity = new NBTTagCompound();
        identity.setString("workflowName", workflow.name);
        // The actual recipe remains in the controller. The physical pattern describes its net IO only.
        return MTItemAssemblyPattern.create(identity, compiled.inputs(), selected);
    }
}
