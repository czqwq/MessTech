package com.MessTech.common.machine.AIC.assembly;

import static kubatech.loaders.ArcFurnaceLoader.ARC_FURNACE_ELECTRODE;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.minecraft.item.ItemStack;

import com.MessTech.common.machine.AIC.assembly.AssemblyMachineCatalog.Configuration;

import appeng.api.storage.data.IAEItemStack;
import gregtech.api.items.MetaGeneratedTool;
import gregtech.common.items.MetaGeneratedTool01;
import gregtech.common.tileentities.machines.multi.MTESpinmatron;
import gregtech.common.tools.ToolTurbineHuge;
import gregtech.common.tools.ToolTurbineLarge;
import gregtech.common.tools.ToolTurbineNormal;
import gregtech.common.tools.ToolTurbineSmall;
import kubatech.loaders.ArcFurnaceElectrode;
import kubatech.tileentity.gregtech.multiblock.MTEIndustrialArcFurnace;

/** Each packaged copy pays the same bill including actual part NBT. */
public final class AssemblyParts {

    private AssemblyParts() {}

    public static boolean flexible(Configuration c) {
        return c.machine() instanceof MTESpinmatron || c.machine() instanceof MTEIndustrialArcFurnace;
    }

    private static boolean rotor(ItemStack stack) {
        if (!(stack.getItem() instanceof MetaGeneratedTool01 tool) || stack.getItemDamage() < 170
            || stack.getItemDamage() > 179) return false;
        var stats = tool.getToolStats(stack);
        var material = MetaGeneratedTool.getPrimaryMaterial(stack);
        return stats != null && stats.getSpeedMultiplier() > 0 && material != null && material.mToolSpeed > 0;
    }

    static long score(Configuration c) {
        long total = 0;
        for (var part : c.materials()
            .stacks()) {
            ItemStack stack = ((IAEItemStack) part).getItemStack();
            if (!rotor(stack)) continue;
            var tool = (MetaGeneratedTool01) stack.getItem();
            var stats = tool.getToolStats(stack);
            double weight = stats instanceof ToolTurbineHuge ? 1
                : stats instanceof ToolTurbineLarge ? 0.75
                    : stats instanceof ToolTurbineNormal ? 0.5 : stats instanceof ToolTurbineSmall ? 0.25 : 0;
            total += (long) Math.floor(tool.getHarvestLevel(stack, "test") * weight) * part.getStackSize();
        }
        return total;
    }

    static IAEItemStack part(Configuration c) {
        for (var resource : c.materials()
            .stacks()) {
            var item = (IAEItemStack) resource;
            if (c.machine() instanceof MTESpinmatron ? rotor(item.getItemStack())
                : ArcFurnaceElectrode.getByStack(item.getItemStack()) != null) return item;
        }
        throw new IllegalArgumentException("materials");
    }

    public static Configuration select(Configuration c, AssemblyResources available, long quantity) {
        if (quantity <= 0) throw new IllegalArgumentException("materials");
        var example = part(c);
        boolean spin = c.machine() instanceof MTESpinmatron;
        var type = ArcFurnaceElectrode.getByStack(example.getItemStack());
        AssemblyResources bill = c.materials()
            .copy();
        long remaining = example.getStackSize();
        bill.add(example, -remaining);
        var parts = available.stacks();
        if (spin) parts.sort(
            Comparator.comparing(
                s -> !(s instanceof IAEItemStack i) || i.getItemStack()
                    .getItemDamage()
                    != example.getItemStack()
                        .getItemDamage()));
        for (var candidate : parts) {
            if (!(candidate instanceof IAEItemStack item)) continue;
            ItemStack stack = item.getItemStack();
            if (spin ? !rotor(stack)
                : ArcFurnaceElectrode.getByStack(stack) != type || ARC_FURNACE_ELECTRODE.usedDurability(stack) < 0
                    || ARC_FURNACE_ELECTRODE.remainingDurability(stack) <= 0)
                continue;
            long take = Math.min(remaining, candidate.getStackSize() / quantity);
            bill.add(candidate, take);
            remaining -= take;
            if (remaining == 0) break;
        }
        if (remaining != 0) throw new IllegalArgumentException("materials");
        if (bill.same(c.materials())) return c;
        var selected = new ArrayList<>(c.selectedItems());
        for (int i = 0; i < selected.size(); i++) {
            if (!selected.get(i)
                .isItemEqual(example.getItemStack())) continue;
            selected.remove(i);
            for (var paid : bill.stacks()) {
                ItemStack item = ((IAEItemStack) paid).getItemStack();
                if (spin ? rotor(item) : ArcFurnaceElectrode.getByStack(item) == type) selected.add(item);
            }
            break;
        }
        return new Configuration(
            c.controller(),
            c.profile(),
            bill,
            c.pools(),
            c.voltage(),
            c.heat(),
            c.glassTier(),
            c.machine(),
            c.selection(),
            c.groupSizes(),
            List.copyOf(selected));
    }
}
