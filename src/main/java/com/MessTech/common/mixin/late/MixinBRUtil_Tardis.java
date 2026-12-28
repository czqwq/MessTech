package com.MessTech.common.mixin.late;

import java.util.List;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.MessTech.common.machine.tardis.TardisPreview;

import blockrenderer6343.client.renderer.WorldSceneRenderer;
import blockrenderer6343.client.utils.BRUtil;

@Mixin(value = BRUtil.class, remap = false)
public abstract class MixinBRUtil_Tardis {

    @Inject(method = "getIngredients", at = @At("RETURN"))
    private static void messTech$countCasings(WorldSceneRenderer renderer,
        CallbackInfoReturnable<List<ItemStack>> cir) {
        if (renderer instanceof TardisPreview preview) preview.countCasings(cir.getReturnValue());
    }
}
