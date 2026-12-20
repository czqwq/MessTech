package com.MessTech.common.recipe;

import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import com.MessTech.common.items.MTNACComponentItems;

import gregtech.api.recipe.BasicUIPropertiesBuilder;
import gregtech.api.recipe.NEIRecipePropertiesBuilder;
import gregtech.api.recipe.maps.AssemblyLineFrontend;
import gregtech.common.tileentities.machines.multi.nanochip.util.CircuitComponent;
import gregtech.nei.GTNEIDefaultHandler;

/** Keep one output slot. AE pattern import treats additional NEI slots as guaranteed co-products. */
final class NanoScaleMatrixFrontend extends AssemblyLineFrontend {

    NanoScaleMatrixFrontend(BasicUIPropertiesBuilder ui, NEIRecipePropertiesBuilder nei) {
        super(ui, nei);
    }

    @Override
    public void prepareRecipe(GTNEIDefaultHandler.CachedDefaultRecipe recipe) {
        super.prepareRecipe(recipe);
        for (var output : recipe.mOutputs) {
            if (!(output instanceof GTNEIDefaultHandler.FixedPositionedStack fixed)) continue;
            CircuitComponent component = MTNACComponentItems.getPacketComponent(fixed.item);
            if (component == null || component.xorResult == null || fixed.realStackSize <= 0) continue;
            fixed.setChance(component.xorSuccessChance);
            fixed.setCustomBadge(component.xorSuccessChance / 100 + "%", alternateText(component, fixed.realStackSize));
        }
    }

    @Override
    protected List<String> handleNEIItemOutputTooltip(List<String> tips,
        GTNEIDefaultHandler.FixedPositionedStack output) {
        tips = super.handleNEIItemOutputTooltip(tips, output);
        CircuitComponent component = MTNACComponentItems.getPacketComponent(output.item);
        if (component != null && component.xorResult != null && output.realStackSize > 0) {
            tips.add(alternateText(component, output.realStackSize));
        }
        return tips;
    }

    private static String alternateText(CircuitComponent component, int amount) {
        ItemStack alternate = MTNACComponentItems.getRealItemStack(component.xorResult, amount);
        return StatCollector.translateToLocalFormatted(
            "machine.nanoscale.matrix.alternate",
            (10000 - component.xorSuccessChance) / 100,
            alternate.getDisplayName());
    }
}
