package com.refinedmods.refinedstorage.legacy.world;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fluids.BlockFluidFinite;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidBlock;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.legacy.RSKey;

/** Source blocks always trade one whole bucket with the network. A flowing cell is never a free bucket. */
final class WorldFluids {

    private static final int BUCKET = FluidContainerRegistry.BUCKET_VOLUME;

    private WorldFluids() {}

    private static Block placement(Fluid fluid) {
        if (fluid == FluidRegistry.WATER) return Blocks.flowing_water;
        if (fluid == FluidRegistry.LAVA) return Blocks.flowing_lava;
        Block block = fluid.getBlock();
        return block instanceof IFluidBlock liquid && liquid.getFluid() == fluid ? block : null;
    }

    private static int sourceMeta(Block block) {
        return block instanceof BlockFluidFinite finite ? finite.getMaxRenderHeightMeta() : 0;
    }

    static boolean canPlace(RSWorld at, RSKey key) {
        FluidStack fluid = key.fluid(BUCKET);
        if (fluid == null || fluid.tag != null
            || !at.mayChangeBlock()
            || (fluid.getFluid() == FluidRegistry.WATER && at.world.provider.isHellWorld)) return false;
        Block target = at.world.getBlock(at.x, at.y, at.z);
        if (target != Blocks.air && !(vanillaLiquid(target) && at.world.getBlockMetadata(at.x, at.y, at.z) != 0)) {
            return false;
        }
        Block block = placement(fluid.getFluid());
        return block != null && !block.hasTileEntity(sourceMeta(block));
    }

    static ItemStack bucket(RSKey key) {
        ItemStack bucket = new ItemStack(Items.bucket);
        ItemStack filled = FluidContainerRegistry.fillFluidContainer(key.fluid(BUCKET), bucket);
        return filled == null ? bucket : filled;
    }

    static boolean place(RSWorld at, RSKey key) {
        if (!canPlace(at, key)) return false;
        WorldServer world = at.world;
        FluidStack fluid = key.fluid(BUCKET);
        Block block = placement(fluid.getFluid());

        // ItemBucket bypasses Forge's normal placement capture. Mirror the event + rollback path here so
        // even liquids which react during onBlockAdded cannot leave their changed blocks on a cancelled place.
        if (world.captureBlockSnapshots || world.restoringBlockSnapshots || !world.capturedBlockSnapshots.isEmpty()) {
            return false;
        }
        world.captureBlockSnapshots = true;
        List<BlockSnapshot> changes;
        try {
            if (!world.setBlock(at.x, at.y, at.z, block, sourceMeta(block), 3)) return false;
            if (block instanceof IFluidBlock && !key.equals(RSKey.of(source(at, block)))) return false;
            changes = new ArrayList<>(world.capturedBlockSnapshots);
            world.capturedBlockSnapshots.clear();
            world.captureBlockSnapshots = false;
        } finally {
            if (world.captureBlockSnapshots) rollbackCapture(world);
        }

        boolean accepted = false;
        try {
            if (changes.isEmpty()) return false;
            BlockEvent.PlaceEvent event = changes.size() == 1
                ? ForgeEventFactory.onPlayerBlockPlace(at.player, changes.get(0), at.direction)
                : ForgeEventFactory.onPlayerMultiBlockPlace(at.player, changes, at.direction);
            if (event.isCanceled()) return false;
            for (BlockSnapshot change : changes) {
                world.markAndNotifyBlock(
                    change.x,
                    change.y,
                    change.z,
                    null,
                    change.getReplacedBlock(),
                    change.getCurrentBlock(),
                    change.flag);
            }
            accepted = true;
            return true;
        } finally {
            if (!accepted) restore(world, changes);
        }
    }

    static void rollbackCapture(WorldServer world) {
        world.captureBlockSnapshots = false;
        List<BlockSnapshot> changes = new ArrayList<>(world.capturedBlockSnapshots);
        world.capturedBlockSnapshots.clear();
        restore(world, changes);
    }

    private static void restore(WorldServer world, List<BlockSnapshot> changes) {
        world.restoringBlockSnapshots = true;
        try {
            for (int i = changes.size() - 1; i >= 0; i--) {
                changes.get(i)
                    .restore(true, false);
            }
        } finally {
            world.restoringBlockSnapshots = false;
        }
    }

    static boolean matches(Block block) {
        return vanillaLiquid(block) || block instanceof IFluidBlock;
    }

    private static boolean vanillaLiquid(Block block) {
        return block == Blocks.water || block == Blocks.flowing_water
            || block == Blocks.lava
            || block == Blocks.flowing_lava;
    }

    private static FluidStack source(RSWorld at, Block block) {
        if (block instanceof IFluidBlock liquid) {
            if (!liquid.canDrain(at.world, at.x, at.y, at.z)) return null;
            FluidStack sample = liquid.drain(at.world, at.x, at.y, at.z, false);
            return sample != null && sample.amount == BUCKET ? sample.copy() : null;
        }
        if (!vanillaLiquid(block) || at.world.getBlockMetadata(at.x, at.y, at.z) != 0) return null;
        boolean water = block == Blocks.water || block == Blocks.flowing_water;
        return new FluidStack(water ? FluidRegistry.WATER : FluidRegistry.LAVA, BUCKET);
    }

    static void drain(RSWorld at, Block block, int meta) {
        FluidStack sample = source(at, block);
        RSKey key = RSKey.of(sample);
        if (key == null || !at.node.matches(key) || at.storage.insert(key, BUCKET, Action.SIMULATE, at.actor) != BUCKET)
            return;
        at.player.hold(new ItemStack(Items.bucket));
        if (!at.allowed(PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) || !at.sameBlock(block, meta)
            || MinecraftForge.EVENT_BUS
                .post(new BlockEvent.BreakEvent(at.x, at.y, at.z, at.world, block, meta, at.player))
            || !at.sameBlock(block, meta)
            || !key.equals(RSKey.of(source(at, block)))) return;

        if (block instanceof IFluidBlock liquid) {
            FluidStack drained = liquid.drain(at.world, at.x, at.y, at.z, true);
            // Some 1.7.10 blocks return a copy even when the underlying removal failed.
            if (!at.world.blockExists(at.x, at.y, at.z) || (at.world.getBlock(at.x, at.y, at.z) == block
                && (at.world.getBlockMetadata(at.x, at.y, at.z) == meta || source(at, block) != null))) return;
            // Forge's BlockFluidFinite computes its return amount after replacing the source with air.
            if (block instanceof BlockFluidFinite && at.world.isAirBlock(at.x, at.y, at.z)) drained = sample;
            if (key.sameFluid(drained)) at.returnResource(key, Math.min(BUCKET, drained.amount));
        } else if (at.world.setBlockToAir(at.x, at.y, at.z)) {
            at.returnResource(key, BUCKET);
        }
    }
}
