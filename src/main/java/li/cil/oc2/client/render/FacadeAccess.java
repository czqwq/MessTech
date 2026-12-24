/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.render;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * A facade is a normal opaque cube. Give vanilla's renderer the appearance of the cover at just
 * this position so biome colours, grass edges, metadata and ambient occlusion use the normal path.
 * The cable's tile entity and its real metadata must never be exposed as the apparent block.
 */
final class FacadeAccess implements IBlockAccess {

    private final IBlockAccess world;
    private final int x, y, z;
    private final Block cover;
    private final int metadata;

    FacadeAccess(IBlockAccess world, int x, int y, int z, Block cover, int metadata) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.cover = cover;
        this.metadata = metadata;
    }

    private boolean center(int a, int b, int c) {
        return x == a && y == b && z == c;
    }

    private boolean available(int a, int b, int c) {
        // A ChunkCache is already bounded. World is also used directly, e.g. for the breaking overlay.
        return !(world instanceof World level) || level.blockExists(a, b, c);
    }

    @Override
    public Block getBlock(int a, int b, int c) {
        if (center(a, b, c)) return cover;
        return available(a, b, c) ? world.getBlock(a, b, c) : Blocks.air;
    }

    @Override
    public TileEntity getTileEntity(int a, int b, int c) {
        return !center(a, b, c) && available(a, b, c) ? world.getTileEntity(a, b, c) : null;
    }

    @Override
    public int getLightBrightnessForSkyBlocks(int a, int b, int c, int minimum) {
        return available(a, b, c) ? world.getLightBrightnessForSkyBlocks(a, b, c, minimum)
            : world.getLightBrightnessForSkyBlocks(x, y, z, minimum);
    }

    @Override
    public int getBlockMetadata(int a, int b, int c) {
        if (center(a, b, c)) return metadata;
        return available(a, b, c) ? world.getBlockMetadata(a, b, c) : 0;
    }

    @Override
    public int isBlockProvidingPowerTo(int a, int b, int c, int side) {
        return available(a, b, c) ? world.isBlockProvidingPowerTo(a, b, c, side) : 0;
    }

    @Override
    public boolean isAirBlock(int a, int b, int c) {
        return !center(a, b, c) && (!available(a, b, c) || world.isAirBlock(a, b, c));
    }

    @Override
    public BiomeGenBase getBiomeGenForCoords(int a, int c) {
        return available(a, y, c) ? world.getBiomeGenForCoords(a, c) : world.getBiomeGenForCoords(x, z);
    }

    @Override
    public int getHeight() {
        return world.getHeight();
    }

    @Override
    public boolean extendedLevelsInChunkCache() {
        return world.extendedLevelsInChunkCache();
    }

    @Override
    public boolean isSideSolid(int a, int b, int c, ForgeDirection side, boolean fallback) {
        if (center(a, b, c)) return true;
        return available(a, b, c) ? world.isSideSolid(a, b, c, side, fallback) : fallback;
    }
}
