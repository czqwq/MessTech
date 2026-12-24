package com.refinedmods.refinedstorage.legacy.craft;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.autocrafting.PatternLayout;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.craft.patterns.PatternData;
import com.refinedmods.refinedstorage.legacy.craft.patterns.PatternRecipes;

/** Bridges the pattern grid, the encoded item and the upstream autocrafting engine. */
public final class RSPattern {

    public static final int PROCESSING_SLOTS = PatternData.PROCESSING_SLOTS;
    private static final String PATTERN = "pattern";
    private static final int TOOLTIP_ROWS = 4;

    private RSPattern() {}

    // Keep an unreadable pattern distinct from an expendable blank until the player explicitly clears it.
    public static boolean encoded(ItemStack stack) {
        return stack != null && stack.hasTagCompound()
            && stack.getTagCompound()
                .hasKey(PatternData.TAG)
            && PATTERN.equals(RSContent.id(stack));
    }

    private static NBTTagCompound tag(ItemStack stack) {
        return encoded(stack) ? stack.getTagCompound()
            .getCompoundTag(PatternData.TAG) : null;
    }

    public static boolean processing(ItemStack stack) {
        NBTTagCompound tag = tag(stack);
        return tag != null && tag.getBoolean("processing");
    }

    public static boolean fuzzy(ItemStack stack) {
        NBTTagCompound tag = tag(stack);
        return tag != null && tag.getBoolean("fuzzy");
    }

    public static UUID id(ItemStack stack) {
        return PatternData.id(tag(stack));
    }

    public static boolean clear(ItemStack stack) {
        if (!encoded(stack) || stack.stackSize != 1) return false;
        stack.getTagCompound()
            .removeTag(PatternData.TAG);
        if (stack.getTagCompound()
            .hasNoTags()) stack.setTagCompound(null);
        return true;
    }

    public static long limit(RSKey key) {
        try {
            return PatternData.limit(key);
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    public static boolean safe(RSKey key) {
        try {
            return PatternData.safe(key);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static ItemStack crafting(World world, RSKey[] inputs) {
        return crafting(world, inputs, false);
    }

    public static ItemStack crafting(World world, RSKey[] inputs, boolean fuzzy) {
        ResourceAmount[] slots = craftingSlots(inputs);
        ResourceAmount output = find(world, slots);
        if (output == null) return null;
        return encode(new PatternData(UUID.randomUUID(), false, fuzzy, slots, new ResourceAmount[] { output }));
    }

    public static ItemStack preview(World world, RSKey[] inputs) {
        ResourceAmount output = find(world, craftingSlots(inputs));
        return output == null ? null : ((RSKey) output.resource()).item((int) output.amount());
    }

    private static ResourceAmount find(World world, ResourceAmount[] slots) {
        if (slots == null) return null;
        try {
            return PatternRecipes.preview(world, slots);
        } catch (RuntimeException exception) {
            RefinedStorage.LOG.debug("Unable to resolve a pattern grid recipe", exception);
            return null;
        }
    }

    private static ResourceAmount[] craftingSlots(RSKey[] inputs) {
        if (inputs == null || inputs.length != PatternData.CRAFTING_SLOTS) return null;
        ResourceAmount[] slots = new ResourceAmount[inputs.length];
        boolean used = false;
        for (int i = 0; i < inputs.length; ++i) {
            RSKey key = inputs[i];
            if (key == null) continue;
            if (key.isFluid() || !safe(key)) return null;
            slots[i] = new ResourceAmount(key, 1);
            used = true;
        }
        return used ? slots : null;
    }

    public static ItemStack processing(RSKey[] inputs, long[] counts, RSKey[] outputs, long[] amounts) {
        return processing(inputs, counts, outputs, amounts, false);
    }

    public static ItemStack processing(RSKey[] inputs, long[] counts, RSKey[] outputs, long[] amounts, boolean fuzzy) {
        return processing(inputs, counts, outputs, amounts, fuzzy, null);
    }

    public static ItemStack processing(RSKey[] inputs, long[] counts, RSKey[] outputs, long[] amounts, boolean fuzzy,
        String[] tags) {
        ResourceAmount[] in = processingSlots(inputs, counts);
        ResourceAmount[] out = processingSlots(outputs, amounts);
        if (in == null || out == null) return null;
        if (tags == null) return encode(new PatternData(UUID.randomUUID(), true, fuzzy, in, out));
        if (tags.length != in.length) return null;
        Map<RSKey, List<String>> options = new HashMap<>();
        for (int i = 0; i < tags.length; i++) {
            String name = tags[i];
            if (name == null || name.isEmpty() || name.equals("=")) continue;
            if (inputs[i] == null || !options.computeIfAbsent(inputs[i], RSPattern::availableTags)
                .contains(name)) {
                return null;
            }
        }
        return encode(new PatternData(UUID.randomUUID(), true, fuzzy, in, out, tags));
    }

    public static List<String> availableTags(RSKey key) {
        try {
            return PatternRecipes.availableTags(key);
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    public static String[] tags(ItemStack stack) {
        PatternData data = display(stack);
        if (data != null && data.processing()) return data.tags();
        String[] defaults = new String[PROCESSING_SLOTS];
        Arrays.fill(defaults, "");
        return defaults;
    }

    private static ResourceAmount[] processingSlots(RSKey[] keys, long[] amounts) {
        if (keys == null || keys.length > PROCESSING_SLOTS || amounts == null || keys.length != amounts.length) {
            return null;
        }
        ResourceAmount[] slots = new ResourceAmount[keys.length];
        boolean used = false;
        for (int i = 0; i < keys.length; ++i) {
            if (keys[i] == null) continue;
            if (amounts[i] < 1 || amounts[i] > limit(keys[i]) || !safe(keys[i])) return null;
            slots[i] = new ResourceAmount(keys[i], amounts[i]);
            used = true;
        }
        return used ? slots : null;
    }

    private static ItemStack encode(PatternData data) {
        NBTTagCompound tag = data.write();
        if (tag == null) return null;
        ItemStack pattern = RSContent.stack(PATTERN, 1);
        pattern.setTagCompound(tag);
        return pattern;
    }

    /** Server only. Re-evaluate the matrix and all container items before using a stored pattern. */
    public static Pattern decode(ItemStack stack, World world) {
        if (world == null || world.isRemote || !encoded(stack) || stack.stackSize != 1) return null;
        try {
            if (!PatternData.fits(stack.getTagCompound())) return null;
            PatternData data = PatternData.read(tag(stack));
            if (data == null) return null;
            PatternLayout layout = PatternRecipes.resolve(data, world);
            return layout == null ? null : new Pattern(data.id(), layout);
        } catch (RuntimeException exception) {
            RefinedStorage.LOG.debug("Ignoring an invalid or unavailable pattern", exception);
            return null;
        }
    }

    public static PatternLayout layout(ItemStack stack, World world) {
        Pattern pattern = decode(stack, world);
        return pattern == null ? null : pattern.layout();
    }

    public static boolean matches(ItemStack stack, World world, Pattern expected) {
        return expected != null && expected.id()
            .equals(id(stack)) && expected.equals(decode(stack, world));
    }

    /** Untrusted slot data for editors, tooltips and searches only. Each call returns new arrays. */
    private static PatternData display(ItemStack stack) {
        try {
            return PatternData.read(tag(stack));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public static ResourceAmount[] inputs(ItemStack stack) {
        PatternData data = display(stack);
        return data == null ? new ResourceAmount[0] : data.inputs();
    }

    public static ResourceAmount[] outputs(ItemStack stack) {
        PatternData data = display(stack);
        return data == null ? new ResourceAmount[0] : data.outputs();
    }

    public static RSKey result(ItemStack stack) {
        for (ResourceAmount output : outputs(stack)) {
            if (output != null) return (RSKey) output.resource();
        }
        return null;
    }

    public static void tooltip(ItemStack stack, List<String> lines) {
        if (!encoded(stack)) {
            lines.add(text("blank"));
            return;
        }
        PatternData data = display(stack);
        if (data == null) {
            lines.add(text("invalid"));
        } else {
            lines.add(text(data.processing() ? "processing" : "crafting"));
            if (data.fuzzy()) lines.add(text("fuzzy"));
            append(lines, "output", PatternRecipes.merge(data.outputs()));
            append(lines, "input", PatternRecipes.merge(data.inputs()));
            if (data.processing()) appendOverrides(lines, data.tags());
        }
        lines.add(text("clear"));
    }

    private static void appendOverrides(List<String> lines, String[] tags) {
        int shown = 0;
        for (int i = 0; i < tags.length; i++) {
            String name = tags[i];
            if (name.isEmpty() || shown++ >= TOOLTIP_ROWS) continue;
            lines.add(name.equals("=") ? text("strict", i + 1) : text("ore", i + 1, name));
        }
        if (shown > TOOLTIP_ROWS) lines.add(text("more", shown - TOOLTIP_ROWS));
    }

    private static void append(List<String> lines, String label, List<ResourceAmount> resources) {
        for (int i = 0; i < resources.size(); ++i) {
            if (i == TOOLTIP_ROWS) {
                lines.add(text("more", resources.size() - i));
                break;
            }
            ResourceAmount amount = resources.get(i);
            RSKey key = (RSKey) amount.resource();
            lines.add(text(key.isFluid() ? label + ".fluid" : label, amount.amount(), key.name()));
        }
    }

    private static String text(String key, Object... args) {
        return StatCollector.translateToLocalFormatted("refinedstorage.pattern." + key, args);
    }
}
