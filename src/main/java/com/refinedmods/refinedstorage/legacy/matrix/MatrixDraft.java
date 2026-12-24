package com.refinedmods.refinedstorage.legacy.matrix;

import java.util.Arrays;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.craft.RSPattern;

/**
 * The two pattern matrices retain their own contents when changing modes. These are resource
 * descriptions only. Neither the vanilla slot list nor the block's drops include ghost entries.
 */
final class MatrixDraft {

    static final int SIDE = RSPattern.PROCESSING_SLOTS;
    static final int CRAFT = 9;

    boolean processing;
    boolean fuzzy;
    final ResourceAmount[] crafting = new ResourceAmount[CRAFT];
    final ResourceAmount[] inputs = new ResourceAmount[SIDE];
    final ResourceAmount[] outputs = new ResourceAmount[SIDE];
    final String[] tags = new String[SIDE];

    void clear() {
        if (processing) {
            Arrays.fill(inputs, null);
            Arrays.fill(outputs, null);
            Arrays.fill(tags, null);
        } else {
            Arrays.fill(crafting, null);
        }
    }

    boolean contains(int index) {
        return index >= 0 && index < (processing ? SIDE * 2 : CRAFT);
    }

    private ResourceAmount[] cells(int index) {
        return !processing ? crafting : index >= SIDE ? outputs : inputs;
    }

    ResourceAmount get(int index) {
        return contains(index) ? cells(index)[index % SIDE] : null;
    }

    void set(int index, ResourceAmount value) {
        if (!contains(index)) return;
        if (processing && index < SIDE
            && (value == null || inputs[index] == null
                || !value.resource()
                    .equals(inputs[index].resource())))
            tags[index] = null;
        cells(index)[index % SIDE] = value;
    }

    /** Select only alternatives derived from the actual input on the server. Never accept a client tag. */
    boolean cycleTag(int index, boolean reverse) {
        if (!processing || index < 0 || index >= SIDE || inputs[index] == null) return false;
        RSKey key = (RSKey) inputs[index].resource();
        if (key.isFluid()) return false;
        List<String> options = RSPattern.availableTags(key);
        tags[index] = nextTag(tags[index], options, reverse);
        return true;
    }

    static String nextTag(String current, List<String> options, boolean reverse) {
        int position = 0;
        if ("=".equals(current)) position = 1;
        else if (current != null && !current.isEmpty()) {
            int index = options.indexOf(current);
            if (index < 0) return null; // A saved tag disappeared from the ore dictionary.
            position = index + 2;
        }
        int next = Math.floorMod(position + (reverse ? -1 : 1), options.size() + 2);
        return switch (next) {
            case 0 -> null;
            case 1 -> "=";
            default -> options.get(next - 2);
        };
    }

    boolean copyFrom(ItemStack pattern) {
        ResourceAmount[] src = RSPattern.inputs(pattern);
        if (empty(src)) return false;
        processing = RSPattern.processing(pattern);
        fuzzy = RSPattern.fuzzy(pattern);
        clear();
        ResourceAmount[] dst = processing ? inputs : crafting;
        System.arraycopy(src, 0, dst, 0, Math.min(src.length, dst.length));
        if (processing) {
            src = RSPattern.outputs(pattern);
            System.arraycopy(src, 0, outputs, 0, Math.min(src.length, outputs.length));
            String[] choices = RSPattern.tags(pattern);
            System.arraycopy(choices, 0, tags, 0, Math.min(choices.length, tags.length));
        }
        return true;
    }

    ItemStack encode(World world) {
        return processing
            ? RSPattern.processing(keys(inputs), amounts(inputs), keys(outputs), amounts(outputs), fuzzy, tags)
            : RSPattern.crafting(world, keys(crafting), fuzzy);
    }

    ItemStack preview(World world) {
        return processing || empty(crafting) ? null : RSPattern.preview(world, keys(crafting));
    }

    boolean hasProcessingRecipe() {
        return !empty(inputs) && !empty(outputs);
    }

    private static boolean empty(ResourceAmount[] values) {
        for (ResourceAmount value : values) {
            if (value != null) return false;
        }
        return true;
    }

    private static RSKey[] keys(ResourceAmount[] values) {
        RSKey[] result = new RSKey[values.length];
        for (int i = 0; i < values.length; i++) {
            if (values[i] != null) result[i] = (RSKey) values[i].resource();
        }
        return result;
    }

    private static long[] amounts(ResourceAmount[] values) {
        long[] result = new long[values.length];
        for (int i = 0; i < values.length; i++) {
            if (values[i] != null) result[i] = values[i].amount();
        }
        return result;
    }

    NBTTagCompound write() {
        NBTTagCompound out = new NBTTagCompound();
        out.setBoolean("Processing", processing);
        out.setBoolean("Fuzzy", fuzzy);
        out.setTag("Crafting", writeCells(crafting, null));
        out.setTag("Inputs", writeCells(inputs, tags));
        out.setTag("Outputs", writeCells(outputs, null));
        return out;
    }

    static MatrixDraft read(NBTTagCompound tag) {
        MatrixDraft draft = new MatrixDraft();
        draft.processing = tag.getBoolean("Processing");
        draft.fuzzy = tag.getBoolean("Fuzzy");
        readCells(tag.getTagList("Crafting", NBT.TAG_COMPOUND), draft.crafting, true, null);
        readCells(tag.getTagList("Inputs", NBT.TAG_COMPOUND), draft.inputs, false, draft.tags);
        readCells(tag.getTagList("Outputs", NBT.TAG_COMPOUND), draft.outputs, false, null);
        return draft;
    }

    private static NBTTagList writeCells(ResourceAmount[] cells, String[] tags) {
        NBTTagList result = new NBTTagList();
        for (int i = 0; i < cells.length; i++) {
            ResourceAmount value = cells[i];
            if (value == null) continue;
            NBTTagCompound entry = ((RSKey) value.resource()).write();
            entry.setByte("Slot", (byte) i);
            entry.setLong("Count", value.amount());
            if (tags != null && tags[i] != null && !tags[i].isEmpty()) entry.setString("OreTag", tags[i]);
            result.appendTag(entry);
        }
        return result;
    }

    private static void readCells(NBTTagList list, ResourceAmount[] cells, boolean crafting, String[] tags) {
        for (int i = 0; i < Math.min(list.tagCount(), cells.length); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            int index = entry.getByte("Slot");
            RSKey key = RSKey.read(entry);
            long count = entry.getLong("Count");
            if (index < 0 || index >= cells.length || key == null || count <= 0) continue;
            if (crafting ? key.isFluid() || count != 1 : count > RSPattern.limit(key)) continue;
            cells[index] = new ResourceAmount(key, count);
            if (tags != null && !key.isFluid()) tags[index] = entry.getString("OreTag");
        }
    }
}
