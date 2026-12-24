package com.refinedmods.refinedstorage.legacy.craft.patterns;

import static com.refinedmods.refinedstorage.legacy.RSKeyTest.sampleItem;
import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.autocrafting.PatternLayout;
import com.refinedmods.refinedstorage.api.autocrafting.PatternType;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RSKey;

public class PatternRecipesTest {

    private final RSKey ingot = sampleItem("example:ingot");
    private final RSKey plate = sampleItem("example:plate");
    private final ResourceAmount input = new ResourceAmount(ingot, 1);
    private final ResourceAmount output = new ResourceAmount(plate, 1);
    private final PatternRecipes.Craft recipe = new PatternRecipes.Craft(output, List.of());

    private PatternData read(NBTTagCompound tag) {
        return PatternData.read(tag, key -> {
            if (key.equals(ingot.write())) return ingot;
            if (key.equals(plate.write())) return plate;
            return null;
        });
    }

    private PatternData crafted() {
        ResourceAmount[] inputs = new ResourceAmount[9];
        inputs[2] = input;
        inputs[8] = input;
        return new PatternData(UUID.randomUUID(), false, false, inputs, new ResourceAmount[] { output });
    }

    @Test
    public void preservesHolesAndRejectsChangedRecipesOrUntrustedOutputCounts() {
        PatternData pattern = crafted();
        NBTTagCompound tag = pattern.write()
            .getCompoundTag(PatternData.TAG);
        PatternData decoded = read(tag);
        assertEquals(pattern.id(), decoded.id());
        assertArrayEquals(pattern.inputs(), decoded.inputs());
        assertNull(PatternRecipes.resolveWith(decoded, inputs -> null));
        assertNull(PatternRecipes.resolveWith(decoded, inputs -> new PatternRecipes.Craft(input, List.of())));
        ResourceAmount bucket = new ResourceAmount(sampleItem("example:bucket"), 1);
        PatternLayout actual = PatternRecipes
            .resolveWith(decoded, inputs -> new PatternRecipes.Craft(output, List.of(bucket)));
        assertEquals(PatternType.INTERNAL, actual.type());
        assertEquals(
            2L,
            actual.ingredients()
                .get(0)
                .amount());
        assertEquals(List.of(bucket), actual.byproducts());
        tag.getTagList("outputs", NBT.TAG_COMPOUND)
            .getCompoundTagAt(0)
            .setLong("amount", 64);
        assertNull(PatternRecipes.resolveWith(read(tag), inputs -> recipe));
    }

    @Test
    public void processingRetainsLastPageAndMergesDuplicateExternalTargets() {
        ResourceAmount[] inputs = new ResourceAmount[81];
        ResourceAmount[] outputs = new ResourceAmount[81];
        inputs[0] = inputs[80] = new ResourceAmount(ingot, 64);
        outputs[1] = outputs[79] = output;
        PatternData pattern = new PatternData(UUID.randomUUID(), true, false, inputs, outputs);
        PatternData decoded = read(
            pattern.write()
                .getCompoundTag(PatternData.TAG));
        assertArrayEquals(inputs, decoded.inputs());
        assertArrayEquals(outputs, decoded.outputs());
        PatternLayout layout = PatternRecipes.resolveWith(
            decoded,
            ignored -> {
                throw new AssertionError("A processing recipe must wait for actual output from the machine");
            });
        assertEquals(PatternType.EXTERNAL, layout.type());
        assertEquals(List.of(new ResourceAmount(plate, 2)), layout.outputs());
        assertTrue(
            layout.byproducts()
                .isEmpty());
        assertEquals(
            128L,
            layout.ingredients()
                .get(0)
                .amount());
    }

    @Test
    public void processingOverridesPersistByInputSlotAndDoNotAlterTheLegacyFormat() {
        ResourceAmount[] inputs = new ResourceAmount[81];
        inputs[0] = inputs[80] = input;
        PatternData pattern = new PatternData(UUID.randomUUID(), true, true, inputs, new ResourceAmount[] { output });
        NBTTagCompound legacy = pattern.write()
            .getCompoundTag(PatternData.TAG);
        assertEquals(1, legacy.getByte("version"));
        assertEquals("", read(legacy).tags()[80]);
        pattern.tags()[0] = "=";
        pattern.tags()[80] = "ingotCopper";
        NBTTagCompound encoded = pattern.write()
            .getCompoundTag(PatternData.TAG);
        assertEquals(2, encoded.getByte("version"));
        assertArrayEquals(pattern.tags(), read(encoded).tags());
        assertEquals(pattern.id(), read(encoded).id());
        encoded.setByte("version", (byte) 1);
        assertNull(read(encoded));
        encoded.setByte("version", (byte) 2);
        encoded.getTagList("outputs", NBT.TAG_COMPOUND)
            .getCompoundTagAt(0)
            .setString("ore", "ingotCopper");
        assertNull(read(encoded));
        pattern.tags()[80] = "ingot\nCopper";
        assertNull(pattern.write());
        pattern.tags()[80] = "";
        pattern.tags()[79] = "=";
        assertNull(pattern.write());
        PatternData craft = crafted();
        craft.tags()[2] = "ingotCopper";
        assertNull(craft.write());
    }

    @Test
    public void strictProcessingSlotSkipsAutomaticAlternativesAndChoicesAreDistinct() {
        PatternAlternatives alternatives = new PatternAlternatives(null, crafted().inputs(), null);
        assertEquals(List.of(ingot), alternatives.forSlot(2, "=", true));
        assertEquals(List.of(ingot), alternatives.forSlot(8, "", false));
        assertEquals(List.of(ingot, plate), alternatives.filter(2, List.of(ingot, plate, plate)));
    }

    @Test
    public void rejectsDuplicateSlotsUnknownResourcesBadAmountsAndFlags() {
        NBTTagCompound tag = crafted().write()
            .getCompoundTag(PatternData.TAG);
        NBTTagList inputs = tag.getTagList("inputs", NBT.TAG_COMPOUND);
        NBTTagCompound first = inputs.getCompoundTagAt(0);
        first.setByte("slot", (byte) 8);
        assertNull(read(tag));
        first.setByte("slot", (byte) -1);
        assertNull(read(tag));
        first.setByte("slot", (byte) 2);
        first.setLong("amount", 2);
        assertNull(read(tag));
        first.setLong("amount", 0);
        assertNull(read(tag));
        first.setLong("amount", 1);
        tag.setByte("fuzzy", (byte) 2);
        assertNull(read(tag));
        tag.setBoolean("fuzzy", true);
        assertTrue(read(tag).fuzzy());
        tag.setBoolean("processing", true);
        first.setLong("amount", Long.MAX_VALUE);
        assertNull(read(tag));
        first.setLong("amount", 1);
        first.setTag("key", sampleItem("example:missing").write());
        assertNull(read(tag));
    }

    @Test
    public void substitutesMustWorkTogetherWithIdenticalRemainders() {
        RSKey other = sampleItem("example:other");
        RSKey changedContainer = sampleItem("example:other_container");
        PatternAlternatives alternatives = new PatternAlternatives(slots -> {
            if (slots[2].resource()
                .equals(changedContainer)) return new PatternRecipes.Craft(output, List.of(input));
            if (slots[2].resource()
                .equals(other)
                && slots[8].resource()
                    .equals(other))
                return null;
            return recipe;
        }, crafted().inputs(), recipe);
        assertEquals(List.of(ingot, other), alternatives.filter(2, List.of(changedContainer, other)));
        assertEquals(List.of(ingot), alternatives.filter(8, List.of(other)));
    }

    @Test
    public void fuzzyRecipeLookupKeepsOriginalFirstAndBoundsCrossProduct() {
        List<RSKey> candidates = new ArrayList<>();
        for (int i = 0; i < 32; ++i) candidates.add(sampleItem("example:ingot_" + i));
        int[] checks = { 0 };
        PatternAlternatives alternatives = new PatternAlternatives(slots -> {
            ++checks[0];
            return recipe;
        }, crafted().inputs(), recipe);
        var first = alternatives.filter(2, candidates);
        var second = alternatives.filter(8, candidates);
        assertEquals(ingot, first.get(0));
        assertEquals(ingot, second.get(0));
        assertEquals(PatternData.MAX_CHOICES, first.size());
        assertEquals(first.size() * second.size() - 1, checks[0]);
        assertTrue(checks[0] <= 32);
    }

    @Test
    public void forgeContainersUseOnePrivateCopyAndDiscardBrokenTools() {
        Item tool = new Item() {

            @Override
            public boolean hasContainerItem(ItemStack stack) {
                return stack.stackSize == 1;
            }

            @Override
            public ItemStack getContainerItem(ItemStack stack) {
                stack.setItemDamage(stack.getItemDamage() + 1);
                stack.getTagCompound()
                    .setBoolean("used", true);
                return stack;
            }
        }.setMaxDamage(4);
        ItemStack original = new ItemStack(tool, 2, 3);
        original.setTagCompound(new NBTTagCompound());
        ItemStack returned = PatternRecipes.remainder(original);
        assertEquals(1, returned.stackSize);
        assertEquals(4, returned.getItemDamage());
        assertTrue(
            returned.getTagCompound()
                .getBoolean("used"));
        assertEquals(2, original.stackSize);
        assertEquals(3, original.getItemDamage());
        assertTrue(
            original.getTagCompound()
                .hasNoTags());
        assertNull(PatternRecipes.remainder(returned));
        assertNull(PatternRecipes.remainder(new ItemStack(new Item())));
    }

    @Test
    public void patternItemMustFitPacketBudgetsAndAvoidRecursiveEmbedding() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setByteArray("data", new byte[129 * 1024]);
        assertFalse(PatternData.fits(tag));
        byte[] noisy = new byte[30 * 1024];
        new Random(73).nextBytes(noisy);
        tag.setByteArray("data", noisy);
        assertFalse(PatternData.fits(tag));
        tag.setByteArray("data", new byte[30 * 1024]);
        assertTrue(PatternData.fits(tag));
        NBTTagCompound child = tag;
        for (int i = 0; i < 40; ++i) {
            NBTTagCompound nested = new NBTTagCompound();
            child.setTag("child", nested);
            child = nested;
        }
        assertFalse(PatternData.fits(tag));
        ItemStack encoded = new ItemStack(new Item());
        encoded.setTagCompound(crafted().write());
        assertFalse(PatternData.safe(sampleItem("example:encoded", encoded)));
    }
}
