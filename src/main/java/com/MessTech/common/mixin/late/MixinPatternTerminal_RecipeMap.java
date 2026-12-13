package com.MessTech.common.mixin.late;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.MessTech.common.pattern.MachinePatternMetadata;

import appeng.api.parts.IPatternTerminal;
import appeng.parts.reporting.PartPatternTerminal;
import appeng.tile.inventory.InvOperation;

@Mixin(value = PartPatternTerminal.class, remap = false)
public abstract class MixinPatternTerminal_RecipeMap implements MachinePatternMetadata.Terminal {

    @Unique
    private NBTTagCompound messtech$recipe = new NBTTagCompound();

    public void messtech$setRecipe(NBTTagCompound recipe) {
        messtech$recipe = recipe;
    }

    public NBTTagCompound messtech$getRecipe() {
        return messtech$recipe;
    }

    @Inject(method = "writeToNBT", at = @At("TAIL"))
    private void messtech$save(NBTTagCompound tag, CallbackInfo ci) {
        tag.setTag("MessTechRecipeProvenance", messtech$recipe.copy());
    }

    @Inject(method = "readFromNBT", at = @At("TAIL"))
    private void messtech$load(NBTTagCompound tag, CallbackInfo ci) {
        messtech$recipe = tag.getCompoundTag("MessTechRecipeProvenance");
    }

    @Inject(method = "onChangeInventory", at = @At("TAIL"))
    private void messtech$loadPattern(IInventory inv, int slot, InvOperation op, ItemStack removed, ItemStack stack,
        CallbackInfo ci) {
        IPatternTerminal terminal = (IPatternTerminal) this;
        if (inv == terminal.getInventoryByName("pattern") && slot == 1 && stack != null) {
            MachinePatternMetadata
                .capture(terminal, stack.hasTagCompound() ? stack.stackTagCompound : new NBTTagCompound());
        }
    }
}
