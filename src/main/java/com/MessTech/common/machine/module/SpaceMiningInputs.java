package com.MessTech.common.machine.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;

import com.MessTech.common.machine.AIC.assembly.AssemblyMETransaction;
import com.MessTech.common.machine.AIC.assembly.AssemblyResources;
import com.MessTech.init.MessTech;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.me.GridAccessException;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchInputBusCompressed;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.common.tileentities.machines.IRecipeProcessingAwareHatch;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import gregtech.common.tileentities.machines.MTEHatchInputME;

/** One miner subtask, including stocking hatches on the elevator. Only rejected refunds outlive the server tick. */
final class SpaceMiningInputs {

    private record Source(int dimension, int x, int y, int z) {

        static Source of(MTEHatch hatch) {
            var tile = hatch.getBaseMetaTileEntity();
            return new Source(
                tile.getWorld().provider.dimensionId,
                tile.getXCoord(),
                tile.getYCoord(),
                tile.getZCoord());
        }
    }

    private final Map<Source, AssemblyResources> pending = new LinkedHashMap<>();
    private final List<MTEHatch> opened = new ArrayList<>();
    private CheckRecipeResult result;
    private boolean settling;
    private Runnable restore;

    boolean hasRefunds() {
        return !pending.isEmpty();
    }

    void begin(SpaceModuleMinerInfinity miner, List<MTEHatchInput> shared) {
        result = CheckRecipeResultRegistry.SUCCESSFUL;
        if (hasRefunds()) return;
        Set<MTEHatch> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        // The elevator lends its fluid inputs only. Do not start its unrelated buses or overwrite its machine status.
        open(shared, seen);
        open(miner.mInputHatches, seen);
        open(miner.mInputBusses, seen);
    }

    private void open(List<? extends MTEHatch> hatches, Set<MTEHatch> seen) {
        for (MTEHatch hatch : hatches) {
            if (!(hatch instanceof IRecipeProcessingAwareHatch aware) || !hatch.isValid() || !seen.add(hatch)) continue;
            try {
                aware.startRecipeProcessing();
                opened.add(hatch);
            } catch (RuntimeException unavailable) {
                result = CheckRecipeResultRegistry.CRASH;
                MessTech.LOG
                    .warn("Could not read a space mining input at {}", hatch.getBaseMetaTileEntity(), unavailable);
            }
        }
    }

    boolean ready() {
        return !hasRefunds() && result.wasSuccessful();
    }

    /** GT consumes by mutating the amounts in the original arrays, including dual inputs and ME slot previews. */
    void snapshot(ItemStack[] items, FluidStack[] fluids) {
        int[] counts = new int[items.length];
        int[] amounts = new int[fluids.length];
        for (int i = 0; i < items.length; i++) counts[i] = items[i].stackSize;
        for (int i = 0; i < fluids.length; i++) amounts[i] = fluids[i].amount;
        restore = () -> {
            for (int i = 0; i < items.length; i++) items[i].stackSize = counts[i];
            for (int i = 0; i < fluids.length; i++) fluids[i].amount = amounts[i];
        };
    }

    private void restoreInputs() {
        if (restore == null) return;
        restore.run();
        restore = null;
    }

    /** GT stocking hatches request a hard stop when extraction falls short. Keep previously settled jobs intact. */
    boolean interceptStop() {
        if (!settling) return false;
        result = CheckRecipeResultRegistry.CRASH;
        return true;
    }

    CheckRecipeResult finish(SpaceModuleMinerInfinity miner, boolean planned) {
        Map<Source, AssemblyMETransaction> withdrawals = new LinkedHashMap<>();
        // Compressed buses turn their temporary slot edits into real withdrawals on end. Close them last so a
        // failed ME extraction restores the previews before any of those edits can reach local storage.
        opened.sort(Comparator.comparing(hatch -> hatch instanceof MTEHatchInputBusCompressed));
        settling = true;
        try {
            for (MTEHatch hatch : opened) {
                if (!planned || !result.wasSuccessful()) restoreInputs();
                try {
                    IRecipeProcessingAwareHatch aware = (IRecipeProcessingAwareHatch) hatch;
                    CheckRecipeResult closed;
                    if (hatch instanceof MTEHatchInputME || hatch instanceof MTEHatchInputBusME
                        || hatch instanceof MTEHatchInputBusCompressed) {
                        Source source = Source.of(hatch);
                        try (AssemblyMETransaction transaction = new AssemblyMETransaction()) {
                            withdrawals.put(source, transaction);
                            closed = hatch instanceof MTEHatchInputBusCompressed bus && restore != null
                                ? closeCompressedBus(bus, miner)
                                : aware.endRecipeProcessing(miner);
                        }
                    } else closed = aware.endRecipeProcessing(miner);
                    if (!closed.wasSuccessful()) result = closed;
                    if (planned && !miner.getCheckRecipeResult()
                        .wasSuccessful()) result = miner.getCheckRecipeResult();
                } catch (RuntimeException unavailable) {
                    result = CheckRecipeResultRegistry.CRASH;
                    MessTech.LOG.warn(
                        "Could not settle a space mining input at {}",
                        hatch.getBaseMetaTileEntity(),
                        unavailable);
                }
            }
            if (!planned || !result.wasSuccessful()) {
                restoreInputs();
                withdrawals.forEach((source, transaction) -> {
                    AssemblyResources left = transaction.rollback();
                    if (!left.isEmpty()) pending.put(source, left);
                });
            }
            return result;
        } finally {
            settling = false;
            opened.clear();
            restore = null;
        }
    }

    /** A compressed bus can commit the first slots before failing on a later slot. Record only the actual delta. */
    private static CheckRecipeResult closeCompressedBus(MTEHatchInputBusCompressed bus,
        SpaceModuleMinerInfinity miner) {
        var before = bus.getStorageList();
        try {
            return bus.endRecipeProcessing(miner);
        } finally {
            var after = bus.getStorageList();
            MachineSource source = new MachineSource((IActionHost) bus.getBaseMetaTileEntity());
            for (IAEItemStack original : before) {
                IAEItemStack current = after.findPrecise(original);
                long taken = original.getStackSize() - (current == null ? 0 : current.getStackSize());
                if (taken > 0) AssemblyMETransaction.record(
                    bus,
                    original.copy()
                        .setStackSize(taken),
                    source);
            }
        }
    }

    /** A miner need not have fluid output hatches. Retry rejected withdrawals at the original input instead. */
    void retryRefunds(SpaceModuleMinerInfinity miner, List<MTEHatchInput> shared) {
        if (!hasRefunds()) return;
        List<MTEHatch> hatches = new ArrayList<>(shared);
        hatches.addAll(miner.mInputHatches);
        hatches.addAll(miner.mInputBusses);
        for (MTEHatch hatch : hatches) {
            if (hatch == null || !hatch.isValid()) continue;
            Source position = Source.of(hatch);
            AssemblyResources resources = pending.get(position);
            if (resources == null) continue;
            try {
                MachineSource source = new MachineSource((IActionHost) hatch.getBaseMetaTileEntity());
                for (IAEStack<?> stack : resources.stacks()) {
                    long amount = stack.getStackSize();
                    IAEStack<?> remainder;
                    if (stack instanceof IAEItemStack item && hatch instanceof MTEHatchInputBusME bus) {
                        remainder = bus.getProxy()
                            .getStorage()
                            .getItemInventory()
                            .injectItems(item.copy(), Actionable.MODULATE, source);
                    } else if (stack instanceof IAEItemStack item && hatch instanceof MTEHatchInputBusCompressed bus) {
                        remainder = bus.injectItems(item.copy(), Actionable.MODULATE, source);
                    } else if (stack instanceof IAEFluidStack fluid && hatch instanceof MTEHatchInputME input) {
                        remainder = input.getProxy()
                            .getStorage()
                            .getFluidInventory()
                            .injectItems(fluid.copy(), Actionable.MODULATE, source);
                    } else continue;
                    long left = remainder == null ? 0 : remainder.getStackSize();
                    if (left < amount) {
                        resources.add(stack, left - amount);
                        miner.markDirty();
                    }
                }
                if (resources.isEmpty()) pending.remove(position);
            } catch (GridAccessException | RuntimeException unavailable) {
                // Retry after this hatch's grid is available again.
            }
        }
    }

    void save(NBTTagCompound nbt) {
        if (!hasRefunds()) return;
        NBTTagList list = new NBTTagList();
        pending.forEach((source, contents) -> {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setIntArray("source", new int[] { source.dimension(), source.x(), source.y(), source.z() });
            entry.setTag("contents", contents.write());
            list.appendTag(entry);
        });
        nbt.setTag("miningRefunds", list);
    }

    void load(NBTTagCompound nbt) {
        pending.clear();
        NBTTagList list = nbt.getTagList("miningRefunds", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            int[] p = entry.getIntArray("source");
            if (p.length != 4) continue;
            AssemblyResources contents = AssemblyResources.read(entry.getTagList("contents", 10));
            if (!contents.isEmpty()) pending.put(new Source(p[0], p[1], p[2], p[3]), contents);
        }
    }
}
