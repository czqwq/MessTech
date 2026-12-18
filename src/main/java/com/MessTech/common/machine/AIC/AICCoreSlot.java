package com.MessTech.common.machine.AIC;

import static com.gtnewhorizon.gtnhlib.util.CoordinatePacker.pack;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.isAir;

import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import com.MessTech.common.block.MTBlocks;
import com.gtnewhorizon.structurelib.structure.AutoPlaceEnvironment;
import com.gtnewhorizon.structurelib.structure.IStructureElementNoPlacement;
import com.gtnewhorizon.structurelib.util.Vec3Impl;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** Render anchor. Checking, previewing and survival building must never edit the world or consume an item. */
final class AICCoreSlot implements IStructureElementNoPlacement<MTAIC> {

    @Override
    public boolean check(MTAIC machine, World world, int x, int y, int z) {
        return isEmpty(world, x, y, z) || world.getBlock(x, y, z) == MTBlocks.aicCore
            && world.getTileEntity(x, y, z) instanceof TileEntityAICCore core
            && core.canBind(machine.getBaseMetaTileEntity());
    }

    @Override
    public boolean couldBeValid(MTAIC machine, World world, int x, int y, int z, ItemStack trigger) {
        return check(machine, world, x, y, z);
    }

    @Override
    public boolean spawnHint(MTAIC machine, World world, int x, int y, int z, ItemStack trigger) {
        return !check(machine, world, x, y, z) && isAir().spawnHint(machine, world, x, y, z, trigger);
    }

    @Override
    public PlaceResult survivalPlaceBlock(MTAIC machine, World world, int x, int y, int z, ItemStack trigger,
        AutoPlaceEnvironment env) {
        return check(machine, world, x, y, z) ? PlaceResult.SKIP : PlaceResult.REJECT;
    }

    private static boolean isEmpty(World world, int x, int y, int z) {
        return world.getBlock(x, y, z) == Blocks.air && world.getTileEntity(x, y, z) == null;
    }

    static TileEntityAICCore claim(IGregTechTileEntity owner, Vec3Impl pos) {
        World world = owner.getWorld();
        int x = pos.get0(), y = pos.get1(), z = pos.get2();
        if (!world.blockExists(x, y, z)) return null;
        boolean placed = isEmpty(world, x, y, z);
        if (placed && !world.setBlock(x, y, z, MTBlocks.aicCore, 0, 2)) return null;
        if (world.getBlock(x, y, z) != MTBlocks.aicCore) return null;
        if (!(world.getTileEntity(x, y, z) instanceof TileEntityAICCore core)) {
            if (placed && world.getTileEntity(x, y, z) == null) world.setBlockToAir(x, y, z);
            return null;
        }
        if (!core.bind(owner)) return null;
        return core;
    }

    static void remove(IGregTechTileEntity owner, Vec3Impl pos) {
        World world = owner.getWorld();
        int x = pos.get0(), y = pos.get1(), z = pos.get2();
        if (!world.blockExists(x, y, z)) {
            AICCoreRemovals.get(world)
                .schedule(pack(x, y, z), pack(owner.getXCoord(), owner.getYCoord(), owner.getZCoord()));
            return;
        }
        if (world.getBlock(x, y, z) == MTBlocks.aicCore
            && world.getTileEntity(x, y, z) instanceof TileEntityAICCore core
            && core.belongsTo(owner)) core.removeAnchor();
    }
}
