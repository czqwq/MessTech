package com.refinedmods.refinedstorage.legacy;

import static org.junit.Assert.*;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.RegistryNamespaced;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidContainerItem;

import org.junit.Test;

public class RSKeyTest {

    // Use local registries so a plain JUnit run does not have to bootstrap FML or change its global id map.
    private final RegistryNamespaced items = new RegistryNamespaced();
    private final Item component = new Item().setHasSubtypes(true)
        .setMaxStackSize(16);

    public RSKeyTest() {
        items.addObject(45001, "example:component", component);
    }

    /** Construct a registered sample without touching the runtime registry or starting Minecraft. */
    public static RSKey sampleItem(String registryName) {
        return sampleItem(registryName, new ItemStack(new Item()));
    }

    public static RSKey sampleItem(String registryName, ItemStack stack) {
        RegistryNamespaced fixture = new RegistryNamespaced();
        fixture.addObject(1, registryName, stack.getItem());
        return RSKey.of(stack, fixture);
    }

    @Test
    public void registryRemapsAndGhostCountsDoNotChangeIdentity() {
        ItemStack ghost = new ItemStack(component, 0, 50004);
        RSKey key = RSKey.of(ghost, items);
        assertEquals("example:component", key.registryName());
        assertEquals("example", key.modId());
        assertEquals(16, key.limit());
        assertFalse(key.isFluid());
        assertTrue(key.sameItem(ghost));
        assertFalse(key.sameItem(null));
        assertFalse(key.sameFluid(null));
        assertNull(key.fluid(1000));
        assertEquals(0, key.item(0).stackSize);
        assertEquals(key, RSKey.of(new ItemStack(component, Integer.MAX_VALUE, 50004), items));
        RegistryNamespaced remapped = new RegistryNamespaced();
        remapped.addObject(45001, "example:other", new Item());
        Item replacement = new Item();
        remapped.addObject(40, "example:component", replacement);
        RSKey restored = RSKey.read(key.write(), remapped);
        assertEquals(key, restored);
        assertEquals(key.hashCode(), restored.hashCode());
        assertSame(
            replacement,
            restored.item(2)
                .getItem());
        assertEquals(
            50004,
            restored.item(2)
                .getItemDamage());
        assertEquals(2, restored.item(2).stackSize);
    }

    @Test
    public void everyBoundaryOwnsItsNestedTags() {
        ItemStack original = new ItemStack(component);
        NBTTagCompound nested = new NBTTagCompound();
        nested.setIntArray("ids", new int[] { 1, 7 });
        original.setTagCompound(new NBTTagCompound());
        original.getTagCompound()
            .setTag("program", nested);
        RSKey key = RSKey.of(original, items);
        Map<RSKey, Integer> index = new HashMap<>();
        index.put(key, 3);
        NBTTagCompound saved = key.write();
        RSKey decoded = RSKey.read(saved, items);
        nested.getIntArray("ids")[0] = 15;
        saved.getCompoundTag("tag")
            .getCompoundTag("program")
            .getIntArray("ids")[0] = 35;
        key.item(1)
            .getTagCompound()
            .getCompoundTag("program")
            .getIntArray("ids")[0] = 99;
        assertEquals(Integer.valueOf(3), index.get(decoded));
        assertArrayEquals(
            new int[] { 1, 7 },
            decoded.item(1)
                .getTagCompound()
                .getCompoundTag("program")
                .getIntArray("ids"));
        assertNotEquals(key, RSKey.of(original, items));
        assertFalse(key.sameItem(original));
        assertTrue(key.sameItem(decoded.item(64)));
    }

    @Test
    public void fuzzyModeIgnoresTagsAndWearButPreservesSubtypes() {
        ItemStack original = new ItemStack(component, 1, 4);
        RSKey plain = RSKey.of(original, items);
        original.setTagCompound(new NBTTagCompound());
        RSKey tagged = RSKey.of(original, items);
        assertFalse(plain.matches(tagged, false));
        assertTrue(plain.matches(tagged, true));
        assertFalse(plain.matches(RSKey.of(new ItemStack(component, 1, 5), items), true));
        assertFalse(plain.matches(null, true));
        Item tool = new Item().setMaxDamage(200);
        items.addObject(31, "example:tool", tool);
        RSKey fresh = RSKey.of(new ItemStack(tool), items);
        RSKey worn = RSKey.of(new ItemStack(tool, 1, 25), items);
        assertFalse(fresh.matches(worn, false));
        assertTrue(fresh.matches(worn, true));
        assertFalse(fresh.matches(plain, true));
    }

    @Test
    public void malformedOrMissingKeysNeverTurnIntoOtherResources() {
        assertNull(RSKey.of((ItemStack) null));
        assertNull(RSKey.of((FluidStack) null));
        assertNull(RSKey.of(new ItemStack(component, -1), items));
        assertNull(RSKey.of(new ItemStack(new Item()), items));
        assertNull(RSKey.read(null));
        assertNull(RSKey.read(new NBTTagCompound(), items));
        NBTTagCompound saved = RSKey.of(new ItemStack(component), items)
            .write();
        assertNull(RSKey.read(saved, new RegistryNamespaced()));
        saved.setString("fluid", "water");
        assertNull(RSKey.read(saved, items));
        saved.removeTag("fluid");
        saved.setInteger("tag", 1);
        assertNull(RSKey.read(saved, items));
        saved.removeTag("tag");
        saved.setInteger("meta", -1);
        assertNull(RSKey.read(saved, items));
        saved.setLong("meta", 1L << 32);
        assertNull(RSKey.read(saved, items));
        saved.removeTag("meta");
        assertNull(RSKey.read(saved, items));
    }

    @Test
    public void missingVariantsUseTheRegistryNameAndConservativeStackLimit() {
        Item obsoleteVariant = new Item() {

            @Override
            public String getItemStackDisplayName(ItemStack stack) {
                throw new IllegalArgumentException("Unknown variant");
            }

            @Override
            public int getItemStackLimit(ItemStack stack) {
                throw new IllegalArgumentException("Unknown variant");
            }
        };
        items.addObject(12, "example:legacy", obsoleteVariant);
        RSKey legacy = RSKey.of(new ItemStack(obsoleteVariant), items);
        assertEquals("example:legacy", legacy.name());
        assertEquals(1, legacy.limit());
    }

    @Test
    public void fluidContainerCallbacksOnlySeePrivateSingleCopies() {
        ItemStack cursor = new ItemStack(new MutatingTank(), 8);
        cursor.setStackDisplayName("held");
        ItemStack original = cursor.copy();
        assertNull(RSFluids.contained(cursor));
        assertNull(RSFluids.empty(cursor));
        assertNull(RSFluids.fill(cursor, null));
        assertTrue(ItemStack.areItemStacksEqual(original, cursor));
    }

    private static final class MutatingTank extends Item implements IFluidContainerItem {

        @Override
        public int getCapacity(ItemStack container) {
            assertEquals(1, container.stackSize);
            return 1000;
        }

        @Override
        public FluidStack getFluid(ItemStack container) {
            container.setStackDisplayName("mutated");
            container.stackSize = 0;
            return null;
        }

        @Override
        public int fill(ItemStack container, FluidStack fluid, boolean execute) {
            throw new AssertionError("Invalid input");
        }

        @Override
        public FluidStack drain(ItemStack container, int amount, boolean execute) {
            throw new AssertionError("Empty tank");
        }
    }
}
