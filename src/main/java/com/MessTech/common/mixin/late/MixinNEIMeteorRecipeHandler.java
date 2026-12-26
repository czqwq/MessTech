package com.MessTech.common.mixin.late;

import java.text.DecimalFormat;
import java.util.List;

import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.MessTech.common.recipe.MTBloodMagicRecipes;
import com.MessTech.common.recipe.MTMeteorSize;

import WayofTime.alchemicalWizardry.client.nei.NEIMeteorRecipeHandler;
import WayofTime.alchemicalWizardry.common.summoning.meteor.Meteor;
import codechicken.nei.NEIServerUtils;
import codechicken.nei.PositionedStack;
import codechicken.nei.recipe.GuiRecipe;
import codechicken.nei.recipe.TemplateRecipeHandler;

/** Split only the NEI copy, so the ritual still sees one meteor ID and rolls against the complete ore pool. */
@Mixin(value = NEIMeteorRecipeHandler.class, remap = false)
public abstract class MixinNEIMeteorRecipeHandler {

    @Inject(method = "getSortedMeteors", at = @At("RETURN"))
    private void messtech$orePages(CallbackInfoReturnable<List<Meteor>> cir) {
        Meteor full = MTBloodMagicRecipes.getChaosMeteor();
        if (full == null) return;
        List<Meteor> display = cir.getReturnValue();
        int index = display.indexOf(full);
        if (index < 0) return;

        display.remove(index);
        display.addAll(index, MTBloodMagicRecipes.displayPages(full));
    }

    // The stock handler normalizes each page separately and approximates the volume with a continuous sphere.
    @Inject(method = "handleItemTooltip", at = @At("HEAD"), cancellable = true)
    private void messtech$oreYield(GuiRecipe<?> gui, ItemStack stack, List<String> tooltip, int index,
        CallbackInfoReturnable<List<String>> cir) {
        Meteor full = MTBloodMagicRecipes.getChaosMeteor();
        if (full == null) return;
        TemplateRecipeHandler.CachedRecipe recipe = ((NEIMeteorRecipeHandler) (Object) this).arecipes.get(index);
        if (!full.focusItem.isItemEqual(
            recipe.getIngredients()
                .get(0).item))
            return;
        for (PositionedStack output : recipe.getOtherStacks()) {
            if (!NEIServerUtils.areStacksSameTypeCrafting(output.item, stack)) continue;
            boolean filler = full.filler.get(0)
                .getBlock()
                .isItemEqual(stack);
            MTMeteorSize size = MTMeteorSize.forOres(full.ores.size());
            int amount = filler ? size.fillerBlocks() : MTMeteorSize.BLOCKS_PER_ORE;
            double percent = 100.0 * amount / size.volume();
            tooltip.add(I18n.format("nei.recipe.meteor.chance", new DecimalFormat("0.#####").format(percent)));
            tooltip.add(I18n.format("nei.recipe.meteor.amount", amount));
            if (filler) tooltip.add(I18n.format("nei.recipe.meteor.filler"));
            cir.setReturnValue(tooltip);
            return;
        }
    }
}
