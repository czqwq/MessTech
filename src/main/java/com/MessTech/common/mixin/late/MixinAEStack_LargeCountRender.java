package com.MessTech.common.mixin.late;

import java.math.BigInteger;

import net.minecraft.client.gui.FontRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.MessTech.common.ae.AELargeCount;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import appeng.api.config.TerminalFontSize;
import appeng.api.storage.data.IAEStack;
import appeng.client.render.StackSizeRenderer;
import appeng.util.item.AEStack;

@Mixin(value = AEStack.class, remap = false)
public abstract class MixinAEStack_LargeCountRender {

    @WrapOperation(
        method = "drawOverlayInGui",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/client/render/StackSizeRenderer;drawStackSize(IIJLnet/minecraft/client/gui/FontRenderer;Lappeng/api/config/TerminalFontSize;)V"))
    private void messtech$drawExactCount(int x, int y, long amount, FontRenderer font, TerminalFontSize size,
        Operation<Void> original) {
        BigInteger exact = AELargeCount.large((IAEStack<?>) (Object) this);
        if (exact == null) {
            original.call(x, y, amount, font, size);
        } else {
            StackSizeRenderer
                .drawStackSize(x, y, AELargeCount.format(exact, size == TerminalFontSize.LARGE ? 3 : 4), font, size);
        }
    }
}
