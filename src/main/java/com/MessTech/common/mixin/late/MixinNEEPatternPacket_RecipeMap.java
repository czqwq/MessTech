package com.MessTech.common.mixin.late;

import net.minecraft.nbt.NBTTagCompound;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import com.github.vfyjxf.nee.network.packet.PacketNEIPatternRecipe;

@Mixin(value = PacketNEIPatternRecipe.class, remap = false)
public interface MixinNEEPatternPacket_RecipeMap {

    @Accessor("input")
    NBTTagCompound messtech$getInput();
}
