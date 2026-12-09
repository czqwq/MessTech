package com.MessTech.common.mixin.late;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.MessTech.common.conduit.MTEnderEssentiaConduit;
import com.MessTech.common.conduit.MTEssentiaSettings;
import com.enderio.core.api.client.gui.ITabPanel;

import crazypants.enderio.conduit.IConduit;
import crazypants.enderio.conduit.gui.GuiExternalConnection;
import crazypants.enderio.conduit.gui.TabFactory;

@Mixin(value = TabFactory.class, remap = false)
public abstract class MixinConduitTabFactory_Essentia {

    @Inject(method = "createPanelForConduit", at = @At("HEAD"), cancellable = true, remap = false)
    private void messtech$essentiaTab(GuiExternalConnection gui, IConduit conduit,
        CallbackInfoReturnable<ITabPanel> callback) {
        if (conduit instanceof MTEnderEssentiaConduit) {
            callback.setReturnValue(new MTEssentiaSettings(gui, (MTEnderEssentiaConduit) conduit));
        }
    }
}
