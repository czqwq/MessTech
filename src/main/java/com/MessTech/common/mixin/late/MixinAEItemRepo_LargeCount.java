package com.MessTech.common.mixin.late;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.MessTech.common.ae.AELargeCount;

import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.client.me.ItemRepo;

@Mixin(value = ItemRepo.class, remap = false)
public abstract class MixinAEItemRepo_LargeCount {

    @Shadow
    @Final
    private IItemList<IAEStack<?>> list;

    @Shadow
    private boolean sizesChanged;

    @Inject(method = "postUpdate(Lappeng/api/storage/data/IAEStack;)V", at = @At("HEAD"))
    private void messtech$invalidateExactSort(IAEStack<?> update, CallbackInfo ci) {
        if (AELargeCount.large(update) != null || AELargeCount.large(list.findPrecise(update)) != null) {
            // Both projections can be Long.MAX_VALUE while the real amount, and therefore its sort position, changes.
            sizesChanged = true;
        }
    }
}
