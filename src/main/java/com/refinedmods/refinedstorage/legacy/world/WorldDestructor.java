package com.refinedmods.refinedstorage.legacy.world;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.block.BlockCommandBlock;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntityFlowerPot;
import net.minecraft.util.AxisAlignedBB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;

import cpw.mods.fml.common.eventhandler.Event;

/** The filter applies to the target in block mode, and to each item stack in pickup mode. */
final class WorldDestructor {

    private WorldDestructor() {}

    static void run(RSWorld at) {
        if (at.node.config.getInteger("mode") == 1) {
            AxisAlignedBB bounds = at.bounds();
            List<EntityItem> items = at.world.getEntitiesWithinAABB(EntityItem.class, bounds);
            if (items.isEmpty() || !at.allowed(PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK)) return;
            for (EntityItem item : items) collect(at, item, bounds, true);
            return;
        }
        if (!at.mayChangeBlock()) return;
        Block block = at.world.getBlock(at.x, at.y, at.z);
        int meta = at.world.getBlockMetadata(at.x, at.y, at.z);
        if (WorldFluids.matches(block)) WorldFluids.drain(at, block, meta);
        else if (!block.isAir(at.world, at.x, at.y, at.z) && !block.getMaterial()
            .isLiquid()) mine(at, block, meta);
    }

    private static void mine(RSWorld at, Block block, int meta) {
        if (block instanceof BlockCommandBlock || block.getBlockHardness(at.world, at.x, at.y, at.z) < 0
            || !at.world.getGameRules()
                .getGameRuleBooleanValue("doTileDrops"))
            return;
        if (at.world.getTileEntity(at.x, at.y, at.z) instanceof RSNode target && target.is("security_manager")) return;
        RSKey target = blockKey(at, block);
        if (target == null || !at.node.matches(target)) return;

        at.player.hold(tool(at.node));
        if (!at.allowed(PlayerInteractEvent.Action.LEFT_CLICK_BLOCK) || !at.sameBlock(block, meta)
            || !block.canHarvestBlock(at.player, meta)
            || !(block.getPlayerRelativeBlockHardness(at.player, at.world, at.x, at.y, at.z) > 0)
            || !hasRoom(at, block, meta, target)
            || !at.sameBlock(block, meta)) return;

        // Use the real Forge break/harvest path. removedByPlayer can veto or defer removal, and harvestBlock
        // can replace the predicted drops, especially for GT machines. Only collect newly spawned entities.
        AxisAlignedBB bounds = at.bounds();
        Set<EntityItem> existing = new HashSet<>(at.world.getEntitiesWithinAABB(EntityItem.class, bounds));
        if (!at.player.theItemInWorldManager.tryHarvestBlock(at.x, at.y, at.z) || !at.loaded()) return;
        for (EntityItem item : at.world.getEntitiesWithinAABB(EntityItem.class, bounds)) {
            if (!existing.contains(item)) collect(at, item, bounds, false);
        }
    }

    private static ItemStack tool(RSNode node) {
        ItemStack pick = new ItemStack(Items.diamond_pickaxe);
        if (node.upgrades("silk_touch_upgrade") > 0) {
            pick.addEnchantment(Enchantment.silkTouch, 1);
        } else {
            for (int level = 3; level > 0; level--) {
                if (node.upgrades("fortune_" + level + "_upgrade") > 0) {
                    pick.addEnchantment(Enchantment.fortune, level);
                    break;
                }
            }
        }
        return pick;
    }

    private static RSKey blockKey(RSWorld at, Block block) {
        // The default 1.7.10 Block.getPickBlock calls client-only Block.getItem. Use the server-safe equivalent.
        Item item = pickItem(at, block);
        if (item == null) return null;
        int meta = item.getHasSubtypes() ? block.getDamageValue(at.world, at.x, at.y, at.z) : 0;
        return RSKey.of(new ItemStack(item, 1, meta));
    }

    private static Item pickItem(RSWorld at, Block block) {
        // Several vanilla blocks expose a different item in the inventory than in the world.
        if (block == Blocks.lit_redstone_ore) return Item.getItemFromBlock(Blocks.redstone_ore);
        if (block == Blocks.lit_furnace) return Item.getItemFromBlock(Blocks.furnace);
        if (block == Blocks.lit_redstone_lamp) return Item.getItemFromBlock(Blocks.redstone_lamp);
        if (block == Blocks.unlit_redstone_torch) return Item.getItemFromBlock(Blocks.redstone_torch);
        if (block == Blocks.piston_head) {
            boolean sticky = (at.world.getBlockMetadata(at.x, at.y, at.z) & 8) != 0;
            return Item.getItemFromBlock(sticky ? Blocks.sticky_piston : Blocks.piston);
        }
        if (block == Blocks.double_stone_slab) return Item.getItemFromBlock(Blocks.stone_slab);
        if (block == Blocks.double_wooden_slab) return Item.getItemFromBlock(Blocks.wooden_slab);
        if (block == Blocks.farmland) return Item.getItemFromBlock(Blocks.dirt);
        if (block == Blocks.melon_stem) return Items.melon_seeds;
        if (block == Blocks.pumpkin_stem) return Items.pumpkin_seeds;
        if (block == Blocks.nether_wart) return Items.nether_wart;
        if (block == Blocks.cake) return Items.cake;
        if (block == Blocks.cauldron) return Items.cauldron;
        if (block == Blocks.unpowered_repeater || block == Blocks.powered_repeater) return Items.repeater;
        if (block == Blocks.cocoa) return Items.dye;
        if (block == Blocks.skull) return Items.skull;
        if (block == Blocks.brewing_stand) return Items.brewing_stand;
        if (block == Blocks.wall_sign || block == Blocks.standing_sign) return Items.sign;
        if (block == Blocks.unpowered_comparator || block == Blocks.powered_comparator) return Items.comparator;
        if (block == Blocks.flower_pot) {
            if (at.world.getTileEntity(at.x, at.y, at.z) instanceof TileEntityFlowerPot pot
                && pot.getFlowerPotItem() != null) return pot.getFlowerPotItem();
            return Items.flower_pot;
        }
        Item item = Item.getItemFromBlock(block);
        // For crops, doors and wires with no registered block item, the base state drops the planting/building item.
        String id = Block.blockRegistry.getNameForObject(block);
        if (item == null && id != null
            && id.startsWith("minecraft:")
            && !block.hasTileEntity(at.world.getBlockMetadata(at.x, at.y, at.z))) {
            return block.getItemDropped(0, at.world.rand, 0);
        }
        return item;
    }

    private static boolean hasRoom(RSWorld at, Block block, int meta, RSKey target) {
        // Do not call getDrops for a live tile during simulation. GT5U BaseMetaTileEntity.getDrops invokes
        // onBaseTEDestroyed. The actual drops can differ from this estimate and stay in-world if they do not fit.
        if (block.hasTileEntity(meta) || at.world.getTileEntity(at.x, at.y, at.z) != null
            || (EnchantmentHelper.getSilkTouchModifier(at.player)
                && block.canSilkHarvest(at.world, at.player, at.x, at.y, at.z, meta))) {
            return at.storage.insert(target, 1, Action.SIMULATE, at.actor) == 1;
        }
        int fortune = EnchantmentHelper.getFortuneModifier(at.player);
        Map<RSKey, Long> totals = new HashMap<>();
        for (ItemStack drop : block.getDrops(at.world, at.x, at.y, at.z, meta, fortune)) {
            RSKey key = RSKey.of(drop);
            if (key != null && drop.stackSize > 0) totals.merge(key, (long) drop.stackSize, Long::sum);
        }
        for (Map.Entry<RSKey, Long> drop : totals.entrySet()) {
            long amount = drop.getValue();
            if (at.storage.insert(drop.getKey(), amount, Action.SIMULATE, at.actor) != amount) return false;
        }
        return true;
    }

    private static void collect(RSWorld at, EntityItem item, AxisAlignedBB bounds, boolean loose) {
        if (!available(at, item, bounds, loose)) return;
        ItemStack stack = item.getEntityItem();
        RSKey key = RSKey.of(stack);
        if (key == null || stack.stackSize <= 0
            || (loose && !at.node.matches(key))
            || at.storage.insert(key, stack.stackSize, Action.SIMULATE, at.actor) <= 0) return;

        EntityItemPickupEvent event = new EntityItemPickupEvent(at.player, item);
        if (MinecraftForge.EVENT_BUS.post(event) || event.getResult() != Event.Result.DEFAULT
            || !available(at, item, bounds, loose)) return;
        stack = item.getDataWatcher()
            .getWatchableObjectItemStack(10);
        if (stack == null || stack.stackSize <= 0 || !key.sameItem(stack) || (loose && !at.node.matches(key))) return;

        // External destinations can run arbitrary inventory callbacks. Reserve the actual entity stack
        // before inserting so a second collector cannot claim it while that insertion is in progress.
        int reserved = stack.stackSize;
        stack.stackSize = 0;
        int left = reserved;
        try {
            long accepted = at.storage.insert(key, reserved, Action.EXECUTE, at.actor);
            left -= (int) Math.max(0, Math.min(reserved, accepted));
        } finally {
            if (item.isDead || item.getDataWatcher()
                .getWatchableObjectItemStack(10) != stack) {
                if (left > 0) at.node.drop(key.item(left));
            } else if (left == 0) {
                item.setDead();
            } else {
                stack.stackSize = left;
                item.setEntityItemStack(stack);
            }
        }
    }

    private static boolean available(RSWorld at, EntityItem item, AxisAlignedBB bounds, boolean loose) {
        // getEntityItem() fabricates a stone stack when the data watcher is empty.
        return at.loaded() && !item.isDead
            && item.worldObj == at.world
            && item.func_145798_i() == null
            && (!loose || item.delayBeforeCanPickup <= 0)
            && item.boundingBox.intersectsWith(bounds)
            && item.getDataWatcher()
                .getWatchableObjectItemStack(10) != null;
    }
}
