package com.MessTech.common.mixin.late;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.MessTech.common.machine.tardis.MTTardisBox;
import com.MessTech.common.machine.tardis.TardisPreview;
import com.gtnewhorizon.structurelib.alignment.constructable.IConstructable;

import blockrenderer6343.client.renderer.ImmediateWorldSceneRenderer;
import blockrenderer6343.integration.nei.GuiMultiblockHandler;

@Mixin(value = GuiMultiblockHandler.class, remap = false)
public abstract class MixinGuiMultiblockHandler_Tardis {

    @Shadow
    protected ImmediateWorldSceneRenderer renderer;
    @Shadow
    protected IConstructable renderingController;

    @Inject(method = "initializeSceneRenderer", at = @At("HEAD"))
    private void messTech$selectPreview(boolean resetCamera, CallbackInfo ci) {
        // BlockRenderer reuses its renderer when switching NEI recipes. Never leak the virtual world to another page.
        if (renderingController instanceof MTTardisBox box) {
            if (!(renderer instanceof TardisPreview preview) || !preview.matches(box)) {
                renderer = new TardisPreview(box);
            }
        } else if (renderer instanceof TardisPreview) {
            renderer = null;
        }
    }
}
