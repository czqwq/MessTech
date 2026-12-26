// SPDX-License-Identifier: LGPL-3.0-or-later
// Adapted from Grihail/extended-height 1.1.4 to chain ArchaicFix biome initialization.
package io.github.extendedheight.mixins.early;

import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.gen.ChunkProviderServer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import io.github.extendedheight.api.ExtendedHeight;
import io.github.extendedheight.api.gen.IParallelTerrain;
import io.github.extendedheight.api.gen.ParallelTerrain;
import io.github.extendedheight.core.ICubicWorld;
import io.github.extendedheight.core.SectionLayout;
import io.github.extendedheight.core.cubic.CubicHooks;

/** Сгенерированный чанк: секции по ванильным индексам переносятся на свои y до populate */
@Mixin(ChunkProviderServer.class)
public abstract class MixinChunkProviderServerLayout {

    @Shadow
    public WorldServer worldObj;

    @WrapOperation(
        method = "originalLoadChunk",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/IChunkProvider;provideChunk(II)Lnet/minecraft/world/chunk/Chunk;",
            remap = true),
        remap = false,
        require = 1,
        allow = 1)
    private Chunk eh$normalizeGenerated(IChunkProvider generator, int x, int z, Operation<Chunk> original) {
        Object cubic = ((ICubicWorld) worldObj).eh$cubic();
        if (cubic != null) {
            // Кубический мир: новая колонка-оболочка с биомами, кубы генерируются отдельно
            return CubicHooks.generateColumn(cubic, x, z);
        }
        // G5: рельеф генератора из пула потоков (готовая колонка или тот же расчёт синхронно)
        Chunk chunk = generator instanceof IParallelTerrain && ExtendedHeight.isExtended(worldObj)
            ? ParallelTerrain.provideChunk(worldObj, (IParallelTerrain) generator, x, z)
            : original.call(generator, x, z);
        SectionLayout.normalize(chunk, ExtendedHeight.getRange(worldObj));
        return chunk;
    }
}
