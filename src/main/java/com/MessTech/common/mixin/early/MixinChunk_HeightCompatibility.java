package com.MessTech.common.mixin.early;

import net.minecraft.world.chunk.Chunk;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import com.MessTech.init.MTHeightChunk;
import com.MessTech.init.MTHeightCompatibility;

@Mixin(Chunk.class)
public abstract class MixinChunk_HeightCompatibility implements MTHeightCompatibility.Storage {

    @Unique
    private MTHeightChunk messtech$hidden;

    @Override
    public void messtech$storeHiddenHeight(MTHeightChunk hidden) {
        messtech$hidden = hidden;
    }

    @Override
    public MTHeightChunk messtech$hiddenHeight() {
        return messtech$hidden;
    }
}
