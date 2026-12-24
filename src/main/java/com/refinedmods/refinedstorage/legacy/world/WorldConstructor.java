package com.refinedmods.refinedstorage.legacy.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.BlockCommandBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityFireworkRocket;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemSeedFood;
import net.minecraft.item.ItemSeeds;
import net.minecraft.item.ItemStack;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.IPlantable;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fluids.FluidContainerRegistry;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.network.impl.node.task.DefaultSchedulingMode;
import com.refinedmods.refinedstorage.api.network.impl.node.task.RandomSchedulingMode;
import com.refinedmods.refinedstorage.api.network.impl.node.task.RoundRobinSchedulingMode;
import com.refinedmods.refinedstorage.api.network.node.SchedulingMode;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.automation.RSAutomation;

/** Block placement, fireworks, loose items and buckets selected by the original RS scheduling modes. */
final class WorldConstructor {

    private static final String CURSOR = "constructorIndex";
    private static final int BUCKET = FluidContainerRegistry.BUCKET_VOLUME;
    private static final SchedulingMode FIRST = new DefaultSchedulingMode();

    private WorldConstructor() {}

    static void run(RSWorld at) {
        RSNode node = at.node;
        List<SchedulingMode.ScheduledTask> tasks = new ArrayList<>(node.filters.length);
        for (int i = 0; i < node.filterSlots(); i++) {
            int slot = i;
            RSKey filter = node.filters[slot];
            if (filter != null) tasks.add(() -> construct(at, slot, filter));
            else RSAutomation.result(node, slot, RSAutomation.OK);
        }
        if (tasks.isEmpty()) return;
        switch (node.config.getInteger("schedule")) {
            case 1 -> {
                int index = Math.max(0, node.data.getInteger(CURSOR));
                RoundRobinSchedulingMode.State state = new RoundRobinSchedulingMode.State(node::markDirty, index);
                new RoundRobinSchedulingMode(state).execute(tasks);
                if (state.getIndex() != index) node.data.setInteger(CURSOR, state.getIndex());
            }
            case 2 -> new RandomSchedulingMode(list -> Collections.shuffle(list, at.world.rand)).execute(tasks);
            default -> FIRST.execute(tasks);
        }
    }

    private static boolean construct(RSWorld at, int slot, RSKey filter) {
        if (!at.loaded() || at.pending()) return true;
        if (!filter.equals(at.node.filters[slot])) return false;
        boolean drop = !filter.isFluid() && at.node.config.getInteger("mode") == 1;
        if (!drop && !canConstruct(at, filter)) {
            RSAutomation.result(at.node, slot, RSAutomation.OK);
            return false;
        }
        int minimum = filter.isFluid() ? BUCKET : 1;
        RSKey key = available(at, filter, minimum);
        if (key == null) {
            long missing = filter.isFluid() ? minimum - at.storage.extract(filter, minimum, Action.SIMULATE, at.actor)
                : 1;
            if (at.loaded()) RSAutomation.request(at.node, slot, filter, missing);
            return false;
        }
        RSAutomation.result(at.node, slot, RSAutomation.OK);
        int requested = drop && at.node.upgrades("stack_upgrade") > 0 ? Math.min(64, key.limit()) : minimum;
        // Check spawn protection before withdrawing from e.g. an extract-only external inventory.
        // Give interaction events the actual debit, never a copy of an item still in storage.
        ItemStack held = key.isFluid() ? WorldFluids.bucket(key) : key.item(requested);
        if (!at.canEdit(held)) return true;
        int taken = (int) at.storage.extract(key, requested, Action.EXECUTE, at.actor);
        if (taken <= 0) {
            RSAutomation.result(at.node, slot, RSAutomation.MISSING);
            return false;
        }

        // Never place a simulated stack. Neighbor callbacks can disconnect the source during a successful placement.
        boolean success = false;
        if (key.isFluid()) at.player.holdBucket(held);
        else {
            held.stackSize = taken;
            at.player.hold(held);
        }
        try {
            if (taken < minimum || !at.loaded()) return true;
            boolean support = !drop && !key.isFluid() && usesSupport(held.getItem());
            if (!at.allowed(PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK, support) || at.player.getHeldItem() != held
                || (!key.isFluid() && (held.stackSize != taken || !key.sameItem(held)))) return true;
            if (key.isFluid()) {
                success = WorldFluids.place(at, key);
            } else if (drop) success = eject(at, held);
            else if (held.getItem() == Items.fireworks) {
                success = at.world
                    .spawnEntityInWorld(new EntityFireworkRocket(at.world, at.x + 0.5, at.y + 0.5, at.z + 0.5, held));
            } else success = place(at, held);
            // A non-placeable first filter (e.g. a torch without support) must not starve the others.
            return success || at.player.getHeldItem() != held || (!key.isFluid() && held.stackSize != taken);
        } finally {
            if (!success) {
                if (key.isFluid()) at.returnResource(key, taken);
                else if (at.player.reclaim(held)) at.returnResource(key, Math.min(taken, held.stackSize));
                if (at.pending()) RSAutomation.result(at.node, slot, RSAutomation.RETURN_BLOCKED);
                else if (taken < minimum) RSAutomation.result(at.node, slot, RSAutomation.MISSING);
            }
        }
    }

    private static RSKey available(RSWorld at, RSKey filter, int minimum) {
        if (at.storage.extract(filter, minimum, Action.SIMULATE, at.actor) == minimum) return filter;
        if (at.node.config.getBoolean("fuzzy")) {
            for (ResourceAmount entry : at.storage.getAll()) {
                if (entry.amount() >= minimum && entry.resource() instanceof RSKey actual
                    && filter.matches(actual, true)
                    && (!actual.isFluid() || WorldFluids.canPlace(at, actual))
                    && at.storage.extract(actual, minimum, Action.SIMULATE, at.actor) == minimum) return actual;
            }
        }
        return null;
    }

    private static boolean canConstruct(RSWorld at, RSKey filter) {
        if (filter.isFluid()) return WorldFluids.canPlace(at, filter);
        ItemStack stack = filter.item(1);
        return stack.getItem() == Items.fireworks || canPlace(at, stack);
    }

    // Modern block items such as wheat seeds are separate classes in 1.7.10. Their onItemUse expects
    // the block BELOW the destination, unlike ItemBlock which accepts a replaceable air destination.
    private static boolean usesSupport(Item item) {
        return item instanceof ItemSeeds || item instanceof ItemSeedFood
            || item == Items.redstone
            || item == Items.reeds
            || item == Items.cauldron
            || item == Items.string
            || item == Items.cake
            || item == Items.flower_pot
            || item == Items.comparator
            || item == Items.repeater
            || item == Items.brewing_stand;
    }

    private static boolean canPlace(RSWorld at, ItemStack stack) {
        if (!at.mayChangeBlock() || at.world.getBlock(at.x, at.y, at.z) != Blocks.air) return false;
        Item item = stack.getItem();
        if (usesSupport(item)) {
            if (at.y <= 0 || !at.world.canMineBlock(at.player, at.x, at.y - 1, at.z)
                || !at.player.canPlayerEdit(at.x, at.y - 1, at.z, ForgeDirection.UP.ordinal(), stack)) return false;
            Block below = at.world.getBlock(at.x, at.y - 1, at.z);
            if (item instanceof IPlantable plant) {
                Block crop = plant.getPlant(at.world, at.x, at.y, at.z);
                return crop != null && !(crop instanceof BlockCommandBlock)
                    && crop != RSContent.block("security_manager")
                    && below.canSustainPlant(at.world, at.x, at.y - 1, at.z, ForgeDirection.UP, plant);
            }
            // ItemReed and ItemRedstone can replace their clicked block instead of placing above it.
            if (below == Blocks.snow_layer || below == Blocks.vine
                || below == Blocks.tallgrass
                || below == Blocks.deadbush) return false;
            return item != Items.redstone || Blocks.redstone_wire.canPlaceBlockAt(at.world, at.x, at.y, at.z);
        }
        // A fake player must never become the owner of the network's security manager.
        return item instanceof ItemBlock && !(Block.getBlockFromItem(item) instanceof BlockCommandBlock)
            && !"security_manager".equals(RSContent.id(stack));
    }

    private static boolean place(RSWorld at, ItemStack stack) {
        if (!canPlace(at, stack)) return false;
        WorldServer world = at.world;
        boolean support = usesSupport(stack.getItem());
        ForgeDirection face = support ? ForgeDirection.UP : at.direction;
        try {
            // Forge posts PlaceEvent/MultiPlaceEvent and restores snapshots + the hand on cancellation.
            boolean used = stack.tryPlaceItemIntoWorld(
                at.player,
                world,
                at.x,
                support ? at.y - 1 : at.y,
                at.z,
                face.ordinal(),
                (face.offsetX + 1) * 0.5f,
                (face.offsetY + 1) * 0.5f,
                (face.offsetZ + 1) * 0.5f);
            // Vanilla ItemBlock can return true even if placeBlockAt failed.
            return used && (stack.stackSize == 0 || !world.isAirBlock(at.x, at.y, at.z));
        } finally {
            // A throwing third-party ItemBlock can leave the entire world in snapshot capture mode.
            if (world.captureBlockSnapshots) WorldFluids.rollbackCapture(world);
        }
    }

    private static boolean eject(RSWorld at, ItemStack stack) {
        // BehaviorDefaultDispenseItem.doDispense does not expose a failed spawn to its caller.
        WorldServer world = at.world;
        EntityItem item = new EntityItem(world, at.x + 0.5, at.y + 0.5, at.z + 0.5, stack);
        double velocity = 0.2 + world.rand.nextDouble() * 0.1;
        item.motionX = at.direction.offsetX * velocity + world.rand.nextGaussian() * 0.045;
        item.motionY = 0.2 + world.rand.nextGaussian() * 0.045;
        item.motionZ = at.direction.offsetZ * velocity + world.rand.nextGaussian() * 0.045;
        // ForgeInternalHandler cancels the vanilla spawn when it replaces an item. Spawn the replacement
        // directly so this intentional cancellation cannot refund a second copy into storage.
        if (stack.getItem()
            .hasCustomEntity(stack)) {
            Entity replacement = stack.getItem()
                .createEntity(world, item, stack);
            if (replacement != null) return world.spawnEntityInWorld(replacement);
        }
        return world.spawnEntityInWorld(item);
    }
}
