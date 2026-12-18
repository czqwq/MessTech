package com.MessTech.common.mixin.late;

import java.util.List;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.MessTech.common.conduit.MTEssentiaSettings;
import com.enderio.core.api.client.gui.ITabPanel;

import crazypants.enderio.conduit.gui.GuiExternalConnection;

/** Extend Ender IO's normal NEI ghost-filter drop handling to the custom conduit tab. */
@Mixin(value = GuiExternalConnection.class, remap = false)
public abstract class MixinGuiExternalConnection_Essentia {

    @Shadow
    @Final
    private List<ITabPanel> tabs;

    @Shadow
    private int activeTab;

    @Inject(method = "handleDragNDrop", at = @At("HEAD"), cancellable = true, remap = false)
    private void messtech$aspectDrop(GuiContainer container, int x, int y, ItemStack stack, int button,
        CallbackInfoReturnable<Boolean> callback) {
        if (stack == null || stack.stackSize <= 0 || activeTab < 0 || activeTab >= tabs.size()) return;
        if (!(tabs.get(activeTab) instanceof MTEssentiaSettings)) return;
        GuiExternalConnection gui = (GuiExternalConnection) (Object) this;
        MTEssentiaSettings settings = (MTEssentiaSettings) tabs.get(activeTab);
        if (settings.setFilterFromItem(x - gui.getGuiLeft(), y - gui.getGuiTop(), stack)) {
            stack.stackSize = 0; // Consume only NEI's dragged display copy, as Ender IO does for fluid filters.
            callback.setReturnValue(true);
        }
    }
}
