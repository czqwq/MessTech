/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.world;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;

import net.minecraft.enchantment.Enchantment;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.Item;
import net.minecraft.item.ItemEnchantedBook;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;

import org.junit.Test;

import li.cil.oc.api.internal.Database;

public class WorldDevicesTest {

    @Test
    public void filteredComponentsCarryEnchantmentLevelsAndStorageCapacityOnly() {
        ItemStack stack = new ItemStack(new Item(), 1);
        stack.setStackDisplayName("Digger");
        NBTTagCompound tag = stack.getTagCompound();
        tag.setInteger("RepairCost", 5);
        tag.setString("oc2:blob", "private-handle");
        NBTTagCompound storage = new NBTTagCompound();
        storage.setInteger("capacity", 12345);
        storage.setString("blob", "private-handle");
        tag.setTag("oc2", storage);
        NBTTagCompound efficiency = enchantment(32, 3);
        efficiency.setString("extra", "private-handle");
        NBTTagList enchantments = new NBTTagList();
        enchantments.appendTag(efficiency);
        enchantments.appendTag(enchantment(127, 2));
        tag.setTag("ench", enchantments);

        Map<String, Object> view = WorldDevices.item(stack);
        assertEquals(
            Map.of(
                "minecraft:custom_name",
                "Digger",
                "minecraft:repair_cost",
                5,
                "minecraft:enchantments",
                Map.of("levels", Map.of("minecraft:efficiency", 3, "127", 2)),
                "minecraft:custom_data",
                Map.of("oc2", Map.of("capacity", 12345))),
            view.get("components"));
        assertFalse(
            view.toString()
                .contains("private-handle"));
        assertEquals("private-handle", storage.getString("blob"));
        assertEquals("private-handle", efficiency.getString("extra"));
    }

    @Test
    public void inventoryPagesIncludeOnlyPublicLoreAndRegisteredEnchantmentDescriptions() {
        ItemStack stack = new ItemStack(new Item(), 1);
        stack.setStackDisplayName("tool");
        NBTTagCompound tag = stack.getTagCompound();
        NBTTagList lore = new NBTTagList();
        lore.appendTag(new NBTTagString("first"));
        lore.appendTag(new NBTTagString("second"));
        tag.getCompoundTag("display")
            .setTag("Lore", lore);
        NBTTagList enchantments = new NBTTagList();
        enchantments.appendTag(enchantment(32, 1));
        enchantments.appendTag(enchantment(32000, 4));
        NBTTagCompound last = enchantment(32, 3);
        last.setString("extra", "private-handle");
        enchantments.appendTag(last);
        tag.setTag("ench", enchantments);
        InventoryBasic inventory = new InventoryBasic("test", false, 1);
        inventory.setInventorySlotContents(0, stack);
        Map<String, Object> view = WorldDevices.allStacks(Items.internal(inventory), 0, 1)
            .get(0);
        assertEquals("first\nsecond", view.get("lore"));
        assertEquals(List.of(description(Enchantment.efficiency, 3)), view.get("enchantments"));
        assertEquals(
            Map.of("levels", Map.of("minecraft:efficiency", 3, "32000", 4)),
            component(stack, "minecraft:enchantments"));
        assertFalse(
            view.toString()
                .contains("private-handle"));
        assertEquals(3, enchantments.tagCount());
    }

    @Test
    public void enchantedBooksUseStoredEnchantmentsAndIgnoreUnrelatedData() {
        ItemStack book = new ItemStack(new ItemEnchantedBook(), 1);
        book.setStackDisplayName("book");
        NBTTagCompound tag = book.getTagCompound();
        NBTTagList stored = new NBTTagList();
        stored.appendTag(enchantment(16, 2));
        for (int i = 1; i < 32; i++) stored.appendTag(new NBTTagCompound());
        stored.appendTag(enchantment(35, 3));
        tag.setTag("StoredEnchantments", stored);
        NBTTagList other = new NBTTagList();
        other.appendTag(enchantment(32, 4));
        tag.setTag("ench", other);
        Map<String, Object> view = WorldDevices.item(book);
        assertEquals(List.of(description(Enchantment.sharpness, 2)), view.get("enchantments"));
        assertEquals(
            Map.of("levels", Map.of("minecraft:sharpness", 2)),
            component(book, "minecraft:stored_enchantments"));
        assertFalse(((Map<?, ?>) view.get("components")).containsKey("minecraft:enchantments"));
        ItemStack ordinary = new ItemStack(new Item(), 1);
        ordinary.setTagCompound((NBTTagCompound) tag.copy());
        assertEquals(
            List.of(description(Enchantment.efficiency, 4)),
            WorldDevices.item(ordinary)
                .get("enchantments"));
    }

    private static Map<String, Object> description(Enchantment enchantment, int level) {
        return Map.of("name", enchantment.getName(), "label", enchantment.getTranslatedName(level), "level", level);
    }

    @Test
    public void capacityUsesOnlyIntTagsAndPrefersLegacyField() {
        ItemStack stack = new ItemStack(new Item(), 1);
        stack.setStackDisplayName("drive");
        NBTTagCompound tag = stack.getTagCompound();
        NBTTagCompound storage = new NBTTagCompound();
        tag.setTag("oc2", storage);
        tag.setInteger("oc2Capacity", 32768);
        storage.setInteger("capacity", 12345);
        assertEquals(Map.of("oc2", Map.of("capacity", 32768)), component(stack, "minecraft:custom_data"));
        tag.setString("oc2Capacity", "not a size");
        assertEquals(Map.of("oc2", Map.of("capacity", 12345)), component(stack, "minecraft:custom_data"));
        storage.setLong("capacity", 12345L);
        assertEquals(
            Map.of("minecraft:custom_name", "drive"),
            WorldDevices.item(stack)
                .get("components"));
        tag.setString("oc2", "private-handle");
        assertEquals(
            Map.of("minecraft:custom_name", "drive"),
            WorldDevices.item(stack)
                .get("components"));
    }

    @Test
    public void enchantmentListHasABoundedScanAndSkipsMalformedEntries() {
        ItemStack stack = new ItemStack(new Item(), 1);
        stack.setStackDisplayName("tool");
        NBTTagList entries = new NBTTagList();
        stack.getTagCompound()
            .setTag("ench", entries);
        entries.appendTag(new NBTTagCompound());
        entries.appendTag(enchantment(-1, 1));
        entries.appendTag(enchantment(32, 0));
        NBTTagCompound malformed = enchantment(32, 1);
        malformed.setString("id", "private-handle");
        entries.appendTag(malformed);
        NBTTagCompound truncated = enchantment(35, 3);
        truncated.setLong("lvl", 0x100000001L);
        entries.appendTag(truncated);
        assertEquals(
            Map.of("minecraft:custom_name", "tool"),
            WorldDevices.item(stack)
                .get("components"));
        for (int i = 0; i < 40; ++i) entries.appendTag(enchantment(100 + i, 1));
        Map<?, ?> enchantments = (Map<?, ?>) component(stack, "minecraft:enchantments");
        Map<?, ?> levels = (Map<?, ?>) enchantments.get("levels");
        assertEquals(27, levels.size());
        assertEquals(1, levels.get("126"));
        assertFalse(levels.containsKey("127"));
        assertEquals(45, entries.tagCount());
    }

    private static NBTTagCompound enchantment(int id, int level) {
        NBTTagCompound entry = new NBTTagCompound();
        entry.setShort("id", (short) id);
        entry.setShort("lvl", (short) level);
        return entry;
    }

    private static Object component(ItemStack stack, String key) {
        Map<?, ?> components = (Map<?, ?>) WorldDevices.item(stack)
            .get("components");
        return components.get(key);
    }

    @Test
    public void storingAnItemCopiesItsDataAndReportsReplacement() {
        Database database = new SingleDatabase();
        ItemStack stack = new ItemStack(new Item(), 5);
        stack.setStackDisplayName("first");
        assertFalse(WorldDevices.NativeDatabase.store(database, 0, stack));
        stack.setStackDisplayName("second");
        assertEquals(
            "first",
            database.getStackInSlot(0)
                .getDisplayName());
        assertFalse(WorldDevices.NativeDatabase.compare(database, 0, stack, true));
        assertTrue(WorldDevices.NativeDatabase.compare(database, 0, stack, false));
        assertTrue(WorldDevices.NativeDatabase.store(database, 0, stack));
        assertTrue(WorldDevices.NativeDatabase.compare(database, 0, stack, true));
        assertFalse(WorldDevices.NativeDatabase.compare(database, 0, null, false));
        assertThrows(IllegalArgumentException.class, () -> WorldDevices.NativeDatabase.store(database, 1, stack));
        assertThrows(
            IllegalArgumentException.class,
            () -> WorldDevices.NativeDatabase.compare(database, -1, stack, true));
        assertThrows(IllegalArgumentException.class, () -> WorldDevices.NativeDatabase.store(new Object(), 0, stack));
    }

    @Test
    public void databaseRejectsMachineStateAndMediaReferencesEvenWithPublicAttributes() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag("display", new NBTTagCompound());
        tag.setInteger("oc2Capacity", 1024);
        assertTrue(WorldDevices.publicItemData(tag));
        for (String key : new String[] { "Hardware", "oc2:blob", "oc2:tunnel", "transposerItems", "oc2:drivers" }) {
            tag.setTag(key, new NBTTagCompound());
            assertFalse(WorldDevices.publicItemData(tag));
            tag.removeTag(key);
        }
    }

    @Test
    public void itemInspectionCannotWriteIntoLiveStack() {
        Item lazy = new Item() {

            @Override
            public String getItemStackDisplayName(ItemStack stack) {
                stack.setTagCompound(new NBTTagCompound());
                return "sample";
            }
        };
        InventoryBasic inventory = new InventoryBasic("test", false, 1);
        inventory.setInventorySlotContents(0, new ItemStack(lazy, 3));
        BusDevices.Inventory device = new BusDevices.Inventory(() -> Items.internal(inventory));
        assertEquals(1, device.getItemSlotCount());
        assertEquals(
            "sample",
            device.getItemStackInSlot(0)
                .get("label"));
        assertFalse(
            inventory.getStackInSlot(0)
                .hasTagCompound());
        assertEquals(
            3,
            WorldDevices.allStacks(Items.internal(inventory), 0, 1)
                .get(0)
                .get("size"));
        assertFalse(
            inventory.getStackInSlot(0)
                .hasTagCompound());
    }

    @Test
    public void cauldronLevelsConserveOneBucket() {
        assertEquals(0, Fluids.Cauldron.volume(0));
        assertEquals(333, Fluids.Cauldron.volume(1));
        assertEquals(666, Fluids.Cauldron.volume(2));
        assertEquals(1000, Fluids.Cauldron.volume(3));
    }

    private static final class SingleDatabase implements Database {

        private ItemStack stack;

        @Override
        public int size() {
            return 1;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return ItemStack.copyItemStack(stack);
        }

        @Override
        public void setStackInSlot(int slot, ItemStack value) {
            stack = value;
        }

        @Override
        public int findStackWithHash(String hash) {
            return -1;
        }
    }
}
