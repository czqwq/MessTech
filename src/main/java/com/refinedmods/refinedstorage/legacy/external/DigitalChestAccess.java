package com.refinedmods.refinedstorage.legacy.external;

import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.oredict.OreDictionary;

import com.gtnewhorizon.gtnhlib.capability.item.ItemIO;
import com.gtnewhorizon.gtnhlib.item.FastImmutableItemStack;
import com.gtnewhorizon.gtnhlib.item.ImmutableItemStack;
import com.gtnewhorizon.gtnhlib.item.InventoryIterator;
import com.refinedmods.refinedstorage.legacy.RSKey;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.common.tileentities.storage.MTEDigitalChestBase;

/**
 * GT exposes only its input/output buffers to IInventory. The first entry in its ItemIO iterator
 * is the bulk store, the second is the very same output stack already counted by ItemAccess.
 * The native iterator updates listeners and persistence, but does not check the cover or ME lock.
 * ItemAccess therefore validates each operation against the corresponding physical buffer first.
 */
final class DigitalChestAccess {

    static final int INPUT = 0;
    static final int OUTPUT = 1;
    private final ItemIO io;

    static DigitalChestAccess resolve(IInventory inventory, int side) {
        if (!(inventory instanceof IGregTechTileEntity tile)
            || !(tile.getMetaTileEntity() instanceof MTEDigitalChestBase chest)) return null;
        ItemIO io = chest.getCapability(ItemIO.class, ForgeDirection.getOrientation(side));
        return io == null ? null : new DigitalChestAccess(io);
    }

    DigitalChestAccess(ItemIO io) {
        this.io = io;
    }

    ItemStack stored() {
        InventoryIterator iterator = io.sourceIterator();
        if (!iterator.hasNext()) return null;
        return snapshot(iterator.next());
    }

    private static ItemStack snapshot(ImmutableItemStack current) {
        if (current == null || current.isEmpty()) return null;
        // The iterator reuses its wrapper, and ImmutableItemStack.toStack() normalizes wildcard damage.
        if (current instanceof FastImmutableItemStack fast) return fast.stack.copy();
        return current.getItemMeta() == OreDictionary.WILDCARD_VALUE ? null : current.toStack();
    }

    ItemStack extract(RSKey key, int amount) {
        InventoryIterator iterator = io.sourceIterator();
        if (!iterator.hasNext()) return null;
        ItemStack current = snapshot(iterator.next());
        if (!key.sameItem(current)) return null;
        return iterator.extract(Math.min(amount, current.stackSize), false);
    }

    int insert(RSKey key, int amount, boolean execute) {
        InventoryIterator iterator = execute ? io.sinkIterator() : io.simulatedSinkIterator();
        if (iterator == null || !iterator.hasNext()) return 0;
        ImmutableItemStack current = iterator.next();
        if (current != null && !current.isEmpty() && !key.sameItem(snapshot(current))) return 0;
        FastImmutableItemStack stack = new FastImmutableItemStack(key.item(amount));
        int meta = Items.feather == null ? stack.stack.getItemDamage() : stack.getItemMeta();
        if (meta == OreDictionary.WILDCARD_VALUE) return 0;
        int remainder = iterator.insert(stack, false);
        return amount - Math.max(0, Math.min(amount, remainder));
    }
}
