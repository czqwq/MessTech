package com.colossalchest2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import com.colossalchest2.ColossalChests.Part;
import com.colossalchest2.storage.Stacks;

/** Filter clicks copy the cursor's type. They never consume or return a real stack. */
public final class WallContainer extends Container {

    public final ChestTile tile;
    public final Part part;
    public final int face;

    public WallContainer(EntityPlayer player, ChestTile tile, int face) {
        this.tile = tile;
        this.face = face;
        part = tile.block().part;
        for (int i = 9; i < 36; i++)
            addSlotToContainer(new Slot(player.inventory, i, 8 + i % 9 * 18, 98 + (i / 9 - 1) * 18));
        for (int i = 0; i < 9; i++) addSlotToContainer(new Slot(player.inventory, i, 8 + i * 18, 156));
    }

    public boolean canInteractWith(EntityPlayer p) {
        return !tile.isInvalid() && p.worldObj.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile
            && tile.getDistanceFrom(p.posX, p.posY, p.posZ) <= 64;
    }

    public int filters() {
        return part.io() ? 9 : part == Part.DISPLAY ? 6 : part == Part.REDSTONE ? 1 : 0;
    }

    @Override
    public boolean enchantItem(EntityPlayer p, int action) {
        if (!canInteractWith(p)) return false;
        if (action >= 0 && action < filters()) {
            ItemStack cursor = p.inventory.getItemStack();
            if (cursor != null && !Stacks.canStore(cursor)) return false;
            tile.filters[action] = Stacks.one(cursor);
        } else if (action == 10 && part.io()) {
            tile.mode = (tile.mode + 1) % 3;
        } else if (action >= 11 && action <= 14 && part == Part.MAGNET) {
            int change = new int[] { -8, -1, 1, 8 }[action - 11];
            tile.range = Math.max(1, Math.min(ColossalChests.maxRadius, tile.range + change));
        } else if (action >= 20 && action < 44 && part == Part.DISPLAY) {
            tile.disabled ^= 1 << (action - 20);
        } else return false;
        if (part == Part.DISPLAY && tile.core() != null) tile.updateStats(tile.core().storage);
        tile.sync();
        return true;
    }

    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        return null;
    }
}
