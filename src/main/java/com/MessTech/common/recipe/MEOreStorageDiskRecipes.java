package com.MessTech.common.recipe;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraftforge.oredict.ShapedOreRecipe;

import com.MessTech.common.items.MTItems;

import appeng.api.AEApi;
import cpw.mods.fml.common.registry.GameRegistry;

/** Fixed-slot recipes for the ore-dictionary-filtered ME cells. */
public final class MEOreStorageDiskRecipes {

    private MEOreStorageDiskRecipes() {}

    public static void register() {
        var definitions = AEApi.instance()
            .definitions();
        ItemStack disk = definitions.items()
            .cell64k()
            .maybeStack(1)
            .orNull();
        ItemStack card = definitions.materials()
            .cardOreFilter()
            .maybeStack(1)
            .orNull();
        if (disk == null || card == null) return;

        // Slots 2-8 produce the general cell and six ore processing stages. Gem and dust have no recipe.
        for (int meta = 0; meta <= 6; meta++) {
            // AE2 caches the recipe output in PatternHelper and copies it for each assembly.
            // Give each physical disk its own identity when it is mounted or first written to.
            ItemStack output = new ItemStack(MTItems.meOreStorageDisk, 1, meta);
            GameRegistry.addRecipe(new FixedOreDiskRecipe(output, disk, card));
        }
    }

    static String[] pattern(int meta) {
        char[] slots = "D        ".toCharArray();
        slots[meta + 1] = 'C';
        return new String[] { new String(slots, 0, 3), new String(slots, 3, 3), new String(slots, 6, 3) };
    }

    static boolean safeToConsume(NBTTagCompound tag) {
        if (tag == null) return true;
        // Inspect AE2 ItemCellInventory and CellUpgrades records directly. Decoding the cell can discard
        // missing items or upgrades, making a nonempty disk appear empty.
        if (tag.getShort("it") != 0 || tag.getLong("ic") != 0) return false;
        for (String key : tag.func_150296_c()) {
            if (key.startsWith("#") || key.startsWith("@")) return false;
        }
        return !tag.hasKey("upgrades") || (tag.hasKey("upgrades", 10) && tag.getCompoundTag("upgrades")
            .hasNoTags());
    }

    private static final class FixedOreDiskRecipe extends ShapedOreRecipe {

        private final int cardSlot;

        private FixedOreDiskRecipe(ItemStack output, ItemStack disk, ItemStack card) {
            super(output, pattern(output.getItemDamage()), 'D', disk, 'C', card);
            setMirrored(false);
            this.cardSlot = output.getItemDamage() + 1;
        }

        @Override
        public boolean matches(InventoryCrafting crafting, World world) {
            if (crafting.getSizeInventory() != 9 || !super.matches(crafting, world)) return false;
            ItemStack disk = crafting.getStackInSlot(0);
            return disk.stackSize == 1 && crafting.getStackInSlot(cardSlot).stackSize == 1
                && safeToConsume(disk.getTagCompound());
        }
    }
}
