package com.MessTech.common.mixin.early;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.AnvilChunkLoader;

import org.spongepowered.asm.mixin.Mixin;

import com.MessTech.init.MTHeightChunk;
import com.MessTech.init.MTHeightCompatibility;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

@Mixin(AnvilChunkLoader.class)
public abstract class MixinAnvilChunkLoader_HeightCompatibility {

    // Both synchronous and asynchronous Forge loads use this method before reading blocks and entities.
    @WrapMethod(method = "checkedReadChunkFromNBT__Async", remap = false, require = 1)
    private Object[] messtech$readVisibleLayers(World world, int x, int z, NBTTagCompound root,
        Operation<Object[]> original) {
        if (!MTHeightCompatibility.active(world)) return original.call(world, x, z, root);
        MTHeightChunk hidden = new MTHeightChunk();
        NBTTagCompound visible = hidden.split(root);
        Object[] result = original.call(world, x, z, visible);
        if (result != null && visible != root) {
            Chunk chunk = (Chunk) result[0];
            hidden.restoreVisibleHeights(chunk);
            ((MTHeightCompatibility.Storage) chunk).messtech$storeHiddenHeight(hidden);
        }
        return result;
    }
}
