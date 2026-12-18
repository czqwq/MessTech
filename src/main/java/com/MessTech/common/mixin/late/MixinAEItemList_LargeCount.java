package com.MessTech.common.mixin.late;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.MessTech.common.ae.AELargeCount;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.HashBasedItemList;
import appeng.util.item.ItemList;

@Mixin(value = { ItemList.class, HashBasedItemList.class }, remap = false)
public abstract class MixinAEItemList_LargeCount {

    @WrapOperation(
        method = "addStorage(Lappeng/api/storage/data/IAEItemStack;)V",
        at = @At(value = "INVOKE", target = "Lappeng/api/storage/data/IAEItemStack;incStackSize(J)V"))
    private void messtech$mergeStorage(IAEItemStack target, long amount, Operation<Void> original,
        IAEItemStack source) {
        AELargeCount.add(target, source);
    }
}
