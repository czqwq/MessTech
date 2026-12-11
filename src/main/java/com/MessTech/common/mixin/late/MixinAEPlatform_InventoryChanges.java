package com.MessTech.common.mixin.late;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;

import com.MessTech.common.ae.AEInventoryChanges;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.IMEMonitorHandlerReceiver;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.util.Platform;

@Mixin(value = Platform.class, remap = false)
public abstract class MixinAEPlatform_InventoryChanges {

    @WrapMethod(method = "postListChanges")
    private static <T extends IAEStack<T>> void messtech$compareSnapshots(IItemList<T> before, IItemList<T> after,
        IMEMonitorHandlerReceiver receiver, BaseActionSource source, Operation<Void> original) {
        List<T> changes = AEInventoryChanges.between(before, after);
        if (changes == null) {
            original.call(before, after, receiver, source);
        } else if (!changes.isEmpty()) {
            receiver.postChange(null, changes, source);
        }
    }
}
