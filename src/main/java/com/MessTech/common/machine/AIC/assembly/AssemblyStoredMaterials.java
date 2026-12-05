package com.MessTech.common.machine.AIC.assembly;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import gregtech.api.util.GTWaila;

/** Presentation-only aggregation; totals across independent long-valued jobs may exceed long. */
public final class AssemblyStoredMaterials {

    private final Map<IAEStack<?>, BigInteger> amounts = new LinkedHashMap<>();

    public void add(AssemblyResources resources, long multiplier) {
        for (IAEStack<?> stack : resources.stacks()) {
            IAEStack<?> key = stack.copy()
                .setStackSize(1);
            BigInteger amount = BigInteger.valueOf(stack.getStackSize())
                .multiply(BigInteger.valueOf(multiplier));
            amounts.merge(key, amount, BigInteger::add);
        }
    }

    public NBTTagList write() {
        NBTTagList list = new NBTTagList();
        amounts.forEach((stack, amount) -> {
            NBTTagCompound tag = new NBTTagCompound();
            stack.writeToNBT(tag);
            tag.setBoolean("assemblyFluid", stack instanceof IAEFluidStack);
            tag.setString("assemblyAmount", amount.toString());
            list.appendTag(tag);
        });
        return list;
    }

    public static List<String> lines(NBTTagList list) {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            boolean fluid = entry.getBoolean("assemblyFluid");
            IAEStack<?> stack = fluid ? AEFluidStack.loadFluidStackFromNBT(entry)
                : AEItemStack.loadItemStackFromNBT(entry);
            if (stack == null) continue;
            String name = stack instanceof IAEItemStack item ? item.getItemStack()
                .getDisplayName()
                : ((IAEFluidStack) stack).getFluidStack()
                    .getLocalizedName();
            if (fluid) name += " (mB)";
            BigInteger amount = new BigInteger(entry.getString("assemblyAmount"));
            lines.add(
                amount.bitLength() < 63 ? GTWaila.getStackListLine(name, amount.longValue())
                    : String.format("%,d × %s", amount, name));
        }
        return lines;
    }
}
