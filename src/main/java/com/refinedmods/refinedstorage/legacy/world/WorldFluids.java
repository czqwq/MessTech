package com.refinedmods.refinedstorage.legacy.world;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fluids.BlockFluidFinite;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidBlock;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.legacy.RSFluids;
import com.refinedmods.refinedstorage.legacy.RSKey;

import cpw.mods.fml.common.eventhandler.Event;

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
            changes = finishCapture(world);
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
            notifyChanges(world, changes);
            accepted = true;
            return true;
        } finally {
            if (!accepted) restore(world, changes);
        }
    }

    private static List<BlockSnapshot> finishCapture(WorldServer world) {
        world.captureBlockSnapshots = false;
        List<BlockSnapshot> changes = new ArrayList<>(world.capturedBlockSnapshots);
        world.capturedBlockSnapshots.clear();
        return changes;
    }

    private static void notifyChanges(WorldServer world, List<BlockSnapshot> changes) {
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
    }

    static void rollbackCapture(WorldServer world) {
        restore(world, finishCapture(world));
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
        if (!at.world.blockExists(at.x, at.y, at.z) || at.world.getBlock(at.x, at.y, at.z) != block) return null;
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
        // The bucket API cannot roll back a direct mutation of a tile's internal tank.
        if (block.hasTileEntity(meta) || at.world.getTileEntity(at.x, at.y, at.z) != null) return;
        FluidStack sample = source(at, block);
        RSKey key = RSKey.of(sample);
        if (key == null || !at.node.matches(key) || at.storage.insert(key, BUCKET, Action.SIMULATE, at.actor) != BUCKET)
            return;
        ItemStack bucket = new ItemStack(Items.bucket);
        at.player.holdBucket(bucket);
        if (!at.allowed(PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) || !at.sameBlock(block, meta)
            || MinecraftForge.EVENT_BUS
                .post(new BlockEvent.BreakEvent(at.x, at.y, at.z, at.world, block, meta, at.player))
            || at.player.getHeldItem() != bucket
            || !at.mayChangeBlock()
            || !at.sameBlock(block, meta)
            || !key.equals(RSKey.of(source(at, block)))) return;

        // A modded bucket handler may remove the source itself. Never drain it a second time, or credit
        // a result whose fluid, tags or volume differ from the source we simulated.
        // Post before capturing world writes. Protection handlers own their side effects and can also
        // break the panel. Rolling their writes back could restore an already-dropped tile.
        MovingObjectPosition target = new MovingObjectPosition(
            at.x,
            at.y,
            at.z,
            at.direction.getOpposite()
                .ordinal(),
            Vec3.createVectorHelper(at.x + 0.5, at.y + 0.5, at.z + 0.5));
        FillBucketEvent event = new FillBucketEvent(at.player, bucket, at.world, target);
        if (MinecraftForge.EVENT_BUS.post(event) || event.getResult() == Event.Result.DENY) return;
        if (event.getResult() == Event.Result.ALLOW) {
            if (event.result != null && event.result.stackSize == 1
                && sample.isFluidStackIdentical(RSFluids.contained(event.result))
                && at.world.blockExists(at.x, at.y, at.z)
                && at.world.getBlock(at.x, at.y, at.z) == Blocks.air) {
                // Some legacy handlers also install their result into the fake player's inventory.
                at.player.reclaim(event.result);
                at.returnResource(key, BUCKET);
            }
            return;
        }
        if (!at.mayChangeBlock() || !at.sameBlock(block, meta)
            || at.player.getHeldItem() != bucket
            || !sample.isFluidStackIdentical(source(at, block))) return;
        WorldServer world = at.world;
        List<BlockSnapshot> changes;
        world.captureBlockSnapshots = true;
        try {
            if (!drainBucket(at, block, sample) || world.capturedBlockSnapshots.isEmpty()
                || !world.blockExists(at.x, at.y, at.z)
                || world.getBlock(at.x, at.y, at.z) != Blocks.air) return;
            changes = finishCapture(world);
        } finally {
            if (world.captureBlockSnapshots) rollbackCapture(world);
        }
        try {
            notifyChanges(world, changes);
        } finally {
            at.returnResource(key, BUCKET);
        }
    }

    private static boolean drainBucket(RSWorld at, Block block, FluidStack sample) {
        if (block instanceof IFluidBlock liquid) {
            FluidStack drained = liquid.drain(at.world, at.x, at.y, at.z, true);
            // Forge's BlockFluidFinite computes its return amount after replacing the source with air.
            return block instanceof BlockFluidFinite || sample.isFluidStackIdentical(drained);
        }
        return at.world.setBlockToAir(at.x, at.y, at.z);
    }
}
