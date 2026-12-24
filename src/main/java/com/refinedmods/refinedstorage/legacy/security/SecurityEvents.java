package com.refinedmods.refinedstorage.legacy.security;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.BlockEvent;

import com.refinedmods.refinedstorage.legacy.RSBlock;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSInteraction;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/** Covers vanilla tools and Forge-aware fake players in addition to the checks in the RS menus and tools. */
public final class SecurityEvents {

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void interact(PlayerInteractEvent event) {
        if (event.action == PlayerInteractEvent.Action.RIGHT_CLICK_AIR || event.world.isRemote) return;
        if (!event.world.blockExists(event.x, event.y, event.z)
            || !(event.world.getBlock(event.x, event.y, event.z) instanceof RSBlock)) return;
        RSNode node = RSNode.at(event.world, event.x, event.y, event.z);
        if (node == null) return;
        EntityPlayer player = event.entityPlayer;
        ItemStack held = player.getCurrentEquippedItem();
        if (event.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK && player.isSneaking()
            && !(player instanceof FakePlayer)
            && "security_card".equals(RSContent.id(held))
            && SecurityCards.player(held) == null
            && SecurityHistory.release(node.network, player)) {
            event.setCanceled(true);
            player.addChatMessage(new ChatComponentTranslation("refinedstorage.security.released"));
            return;
        }
        boolean placing = player.isSneaking() && held != null && held.getItem() instanceof ItemBlock;
        boolean breaking = event.action == PlayerInteractEvent.Action.LEFT_CLICK_BLOCK && !node.is("storage_monitor");
        boolean pairing = event.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK && node.is("network_receiver")
            && "network_card".equals(RSContent.id(held));
        Permission permission = placing || breaking || pairing ? Permission.BUILD : Permission.OPEN;
        boolean binding = permission == Permission.OPEN && RSContent.isWireless(RSContent.id(held));
        boolean allowed = binding ? RSAccess.allowsPlayerNetwork(node.network, player, permission)
            : RSAccess.allows(node, player, permission);
        if (!allowed) {
            event.setCanceled(true);
            denied(player);
        } else if (event.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK && held != null
            && RSContent.id(held)
                .isEmpty()
            && event.useBlock != Event.Result.DENY
            && event.useItem != Event.Result.DENY
            && RSInteraction.use(node, player, held, event.face)) {
                // Sneaking bypasses Block.onBlockActivated for vanilla dyes and most third-party wrenches.
                event.setCanceled(true);
            }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void breakBlock(BlockEvent.BreakEvent event) {
        if (event.world.isRemote || !(event.block instanceof RSBlock)) return;
        RSNode node = RSNode.at(event.world, event.x, event.y, event.z);
        if (node != null && !RSAccess.allows(node, event.getPlayer(), Permission.BUILD)) {
            event.setCanceled(true);
            denied(event.getPlayer());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void place(BlockEvent.PlaceEvent event) {
        if (event.world.isRemote) return;
        if (event instanceof BlockEvent.MultiPlaceEvent multi) {
            for (BlockSnapshot snapshot : multi.getReplacedBlockSnapshots()) {
                if (!canPlace(event.world, snapshot.x, snapshot.y, snapshot.z, event.player)) {
                    event.setCanceled(true);
                    denied(event.player);
                    return;
                }
            }
        } else if (event.placedBlock instanceof RSBlock
            && !canPlace(event.world, event.x, event.y, event.z, event.player)) {
                event.setCanceled(true);
                denied(event.player);
            }
    }

    private static boolean canPlace(World world, int x, int y, int z, EntityPlayer player) {
        if (!(world.getBlock(x, y, z) instanceof RSBlock)) return true;
        RSNode node = RSNode.at(world, x, y, z);
        return node == null || RSAccess.canConnect(node, player);
    }

    private static void denied(EntityPlayer player) {
        if (player != null && !(player instanceof FakePlayer)) {
            player.addChatMessage(new ChatComponentTranslation("refinedstorage.security.denied"));
        }
    }
}
