package com.MessTech.common.mixin.late;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.inventory.InventoryCrafting;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.MessTech.common.pattern.MachinePatternMedium;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.crafting.ICraftingMedium;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.MachineSource;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.crafting.MECraftingInventory;
import appeng.me.cache.CraftingGridCache;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.util.inv.MEInventoryCrafting;

/** Bulk dispatch for our machine inputs and assembly uplinks when ProgHatches is absent. */
@Mixin(value = CraftingCPUCluster.class, remap = false)
public abstract class MixinCraftingCPU_MachinePatternBatch {

    @Shadow
    private MECraftingInventory inventory;
    @Shadow
    private MachineSource machineSrc;
    @Shadow
    private IItemList<IAEStack<?>> waitingFor;
    @Shadow
    protected CraftingCPUCluster.finalOutput finalOutput;

    @Shadow
    protected abstract boolean isCraftingDiagnosticsEnabled();

    @Shadow
    protected abstract void postChange(IAEStack<?> stack, BaseActionSource source);

    @Shadow
    protected abstract void postCraftingStatusChange(IAEStack<?> stack);

    @WrapOperation(
        method = "executeCrafting",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/api/networking/crafting/ICraftingMedium;pushPattern(Lappeng/api/networking/crafting/ICraftingPatternDetails;Lnet/minecraft/inventory/InventoryCrafting;)Z"))
    private boolean messtech$batch(ICraftingMedium medium, ICraftingPatternDetails details, InventoryCrafting table,
        Operation<Boolean> original, IEnergyGrid energy, CraftingGridCache cache,
        @Local Map.Entry<ICraftingPatternDetails, CraftingCPUCluster.TaskProgress> entry) {
        // Diagnostic sessions are counted per run by AE. Keep that path intact.
        if (!(medium instanceof MachinePatternMedium.Bulk bulk) || !(table instanceof MEInventoryCrafting me)
            || details.isCraftable()
            || finalOutput.isFakeCrafting()
            || isCraftingDiagnosticsEnabled()) return original.call(medium, details, table);
        var progress = (MixinCraftingTaskProgress_PatternBatch) entry.getValue();
        long maximum = Math.min(Integer.MAX_VALUE, progress.messtech$getRemaining());
        IItemList<IAEStack<?>> grouped = AEApi.instance()
            .storage()
            .createAEStackList();
        double cost = 0;
        for (int i = 0; i < me.getSizeInventory(); i++) {
            var input = me.getAEStackInSlot(i);
            if (input == null || input.getStackSize() <= 0) continue;
            grouped.add(input.copy());
            cost += (double) input.getStackSize() / input.getAmountPerUnit();
            maximum = Math.min(maximum, Math.max(1, bulk.batchInputLimit() / input.getStackSize()));
        }
        List<IAEStack<?>> inputs = new ArrayList<>();
        for (var input : grouped) {
            inputs.add(input);
            maximum = Math.min(maximum, Long.MAX_VALUE / input.getStackSize());
            var available = inventory.extractItems(
                input.copy()
                    .setStackSize(Long.MAX_VALUE),
                Actionable.SIMULATE,
                machineSrc);
            long extra = available == null ? 0 : available.getStackSize() / input.getStackSize();
            maximum = 1 + Math.min(maximum - 1, extra);
        }
        for (var output : details.getCondensedAEOutputs()) if (output != null && output.getStackSize() > 0)
            maximum = Math.min(maximum, Long.MAX_VALUE / output.getStackSize());
        if (cost > 0 && maximum > 1) {
            double available = energy.extractAEPower(cost * maximum, Actionable.SIMULATE, PowerMultiplier.CONFIG);
            maximum = Math.min(maximum, (long) Math.floor((available + 0.01) / cost));
        }
        if (maximum <= 1 || inputs.isEmpty()) return original.call(medium, details, table);
        List<IAEStack<?>> reserved = new ArrayList<>();
        int accepted = 0;
        try {
            for (var input : inputs) {
                long amount = input.getStackSize() * (maximum - 1);
                var taken = inventory.extractItems(
                    input.copy()
                        .setStackSize(amount),
                    Actionable.MODULATE,
                    machineSrc);
                reserved.add(taken);
                if (taken == null || taken.getStackSize() != amount) return false;
            }
            accepted = bulk.pushPatternMulti(details, me, (int) maximum)[0];
            if (accepted <= 0) return original.call(medium, details, table);
            int extra = accepted - 1;
            progress.messtech$setRemaining(progress.messtech$getRemaining() - extra);
            if (cost > 0) energy.extractAEPower(cost * extra, Actionable.MODULATE, PowerMultiplier.CONFIG);
            for (var output : details.getCondensedAEOutputs()) {
                if (output == null || extra == 0) continue;
                var additional = output.copy()
                    .setStackSize(output.getStackSize() * extra);
                postChange(additional, machineSrc);
                waitingFor.add(additional.copy());
                postCraftingStatusChange(additional.copy());
            }
            return true;
        } finally {
            for (int i = 0; i < reserved.size(); i++) {
                var taken = reserved.get(i);
                if (taken == null) continue;
                long used = inputs.get(i)
                    .getStackSize() * Math.max(0, accepted - 1);
                long remainder = taken.getStackSize() - used;
                if (remainder > 0) inventory.injectItems(
                    taken.copy()
                        .setStackSize(remainder),
                    Actionable.MODULATE,
                    machineSrc);
                if (used > 0) postChange(
                    taken.copy()
                        .setStackSize(used),
                    machineSrc);
            }
        }
    }
}
