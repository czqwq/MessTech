package com.colossalchest2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.item.ItemStack;

public class ToolContainer extends Container {

    private final EntityPlayer player;
    final java.util.List<ColossalChests.Tier> materials;

    public ToolContainer(EntityPlayer p) {
        player = p;
        materials = ColossalChests.Tier.ordered(
            p.worldObj.isRemote ? com.colossalchest2.config.TableSync.view()
                : com.colossalchest2.config.ChestTables.local());
        for (int i = 0; i < 36; i++)
            addSlotToContainer(new net.minecraft.inventory.Slot(p.inventory, i, -10000, -10000));
    }

    @Override
    public ItemStack slotClick(int id, int button, int mode, EntityPlayer p) {
        if (mode == ChestContainer.CUSTOM && !p.worldObj.isRemote) enchantItem(p, id);
        return null;
    }

    @Override
    public boolean enchantItem(EntityPlayer p, int id) {
        if (!canInteractWith(p) || id < 0 || id >= materials.size()) return false;
        ChestItem.select(p.getHeldItem(), materials.get(id));
        p.inventory.markDirty();
        detectAndSendChanges();
        return true;
    }

    public boolean canInteractWith(EntityPlayer p) {
        return p == player && p.getHeldItem() != null
            && p.getHeldItem()
                .getItem() == ColossalChests.tool;
    }
}
