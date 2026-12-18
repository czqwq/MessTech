package com.MessTech.common.conduit;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraftforge.common.util.ForgeDirection;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Redstone reads at a chunk boundary, including the extra neighbour lookups made by redstone dust. */
final class MTLoadedRedstone implements IBlockAccess {

    private final World world;

    private MTLoadedRedstone(World world) {
        this.world = world;
    }

    static int strongestPower(TileEntity tile) {
        World world = tile.getWorldObj();
        int x = tile.xCoord;
        int y = tile.yCoord;
        int z = tile.zCoord;
        // A solid neighbour can conduct strong power from dust that inspects its own neighbours.
        if (world.checkChunksExist(x - 3, y, z - 3, x + 3, y, z + 3)) {
            return world.getStrongestIndirectPower(x, y, z);
        }
        return new MTLoadedRedstone(world).powerAround(x, y, z, false);
    }

    // Mirror World.getIndirectPowerLevelTo and getBlockPowerInput using this view for block callbacks.
    private int powerAround(int x, int y, int z, boolean strongOnly) {
        int power = 0;
        for (ForgeDirection dir : ForgeDirection.VALID_DIRECTIONS) {
            int nx = x + dir.offsetX;
            int ny = y + dir.offsetY;
            int nz = z + dir.offsetZ;
            Block block = getBlock(nx, ny, nz);
            int side = dir.ordinal();
            int value;
            if (strongOnly) value = block.isProvidingStrongPower(this, nx, ny, nz, side);
            else if (block.shouldCheckWeakPower(this, nx, ny, nz, side)) value = powerAround(nx, ny, nz, true);
            else value = block.isProvidingWeakPower(this, nx, ny, nz, side);
            if (value >= 15) return 15;
            power = Math.max(power, value);
        }
        return power;
    }

    @Override
    public Block getBlock(int x, int y, int z) {
        return world.blockExists(x, y, z) ? world.getBlock(x, y, z) : Blocks.air;
    }

    @Override
    public TileEntity getTileEntity(int x, int y, int z) {
        return world.blockExists(x, y, z) ? world.getTileEntity(x, y, z) : null;
    }

    @Override
    public int getBlockMetadata(int x, int y, int z) {
        return world.blockExists(x, y, z) ? world.getBlockMetadata(x, y, z) : 0;
    }

    @Override
    public int isBlockProvidingPowerTo(int x, int y, int z, int side) {
        return getBlock(x, y, z).isProvidingStrongPower(this, x, y, z, side);
    }

    @Override
    public boolean isAirBlock(int x, int y, int z) {
        return getBlock(x, y, z).isAir(this, x, y, z);
    }

    @Override
    public boolean isSideSolid(int x, int y, int z, ForgeDirection side, boolean fallback) {
        return world.blockExists(x, y, z) ? world.getBlock(x, y, z)
            .isSideSolid(this, x, y, z, side) : fallback;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public int getLightBrightnessForSkyBlocks(int x, int y, int z, int minimum) {
        return world.checkChunksExist(x - 1, y, z - 1, x + 1, y, z + 1)
            ? world.getLightBrightnessForSkyBlocks(x, y, z, minimum)
            : minimum << 4;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public BiomeGenBase getBiomeGenForCoords(int x, int z) {
        return world.blockExists(x, 0, z) ? world.getBiomeGenForCoords(x, z) : BiomeGenBase.plains;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public int getHeight() {
        return world.getHeight();
    }

    @Override
    @SideOnly(Side.CLIENT)
    public boolean extendedLevelsInChunkCache() {
        return false;
    }
}
