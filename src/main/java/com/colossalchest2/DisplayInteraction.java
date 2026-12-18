package com.colossalchest2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import com.colossalchest2.storage.Stacks;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

public final class DisplayInteraction {

    public static boolean mining(EntityPlayer player) {
        ItemStack held = player.getHeldItem();
        return held != null && (held.getItem()
            .getToolClasses(held)
            .contains("pickaxe") || held.func_150997_a(ColossalChests.Part.DISPLAY.block) > 1);
    }

    @SubscribeEvent
    public void click(PlayerInteractEvent event) {
        if (event.action != PlayerInteractEvent.Action.LEFT_CLICK_BLOCK || event.face < 0
            || event.face >= 6
            || event.world.getBlock(event.x, event.y, event.z) != ColossalChests.Part.DISPLAY.block) return;
        EntityPlayer player = event.entityPlayer;
        if (mining(player)) return;
        if (!(event.world.getTileEntity(event.x, event.y, event.z) instanceof ChestTile tile)
            || !tile.enabled(event.face, 0)) return;
        CoreTile core = tile.core();
        ItemStack type = tile.filters[event.face];
        event.setCanceled(true);
        if (core == null) return;
        if (type == null || event.world.isRemote || player.getDistanceSq(event.x + .5, event.y + .5, event.z + .5) > 64)
            return;
        long n = core.storage.extract(type, player.isSneaking() ? 1 : type.getMaxStackSize(), false);
        if (n <= 0) return;
        ItemStack stack = Stacks.copy(type, (int) n);
        ItemStack held = player.getHeldItem();
        if (held == null) player.inventory.setInventorySlotContents(player.inventory.currentItem, stack);
        else {
            if (Stacks.same(held, stack)) {
                int move = Math.min(stack.stackSize, Math.max(0, held.getMaxStackSize() - held.stackSize));
                held.stackSize += move;
                stack.stackSize -= move;
            }
            if (stack.stackSize > 0) ChestTile.give(player, stack);
        }
        player.inventory.markDirty();
        tile.updateStats(core.storage);
    }
}
