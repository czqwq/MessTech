package com.refinedmods.refinedstorage.legacy.matrix;

import java.util.Arrays;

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

    void clear() {
        if (processing) {
            Arrays.fill(inputs, null);
            Arrays.fill(outputs, null);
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
        if (contains(index)) cells(index)[index % SIDE] = value;
    }

    void copyFrom(ItemStack pattern) {
        processing = RSPattern.processing(pattern);
        fuzzy = RSPattern.fuzzy(pattern);
        clear();
        ResourceAmount[] src = RSPattern.inputs(pattern);
        ResourceAmount[] dst = processing ? inputs : crafting;
        System.arraycopy(src, 0, dst, 0, Math.min(src.length, dst.length));
        if (processing) {
            src = RSPattern.outputs(pattern);
            System.arraycopy(src, 0, outputs, 0, Math.min(src.length, outputs.length));
        }
    }

    ItemStack encode(World world) {
        return processing
            ? RSPattern.processing(keys(inputs), amounts(inputs), keys(outputs), amounts(outputs), fuzzy)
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
        out.setTag("Crafting", writeCells(crafting));
        out.setTag("Inputs", writeCells(inputs));
        out.setTag("Outputs", writeCells(outputs));
        return out;
    }

    static MatrixDraft read(NBTTagCompound tag) {
        MatrixDraft draft = new MatrixDraft();
        draft.processing = tag.getBoolean("Processing");
        draft.fuzzy = tag.getBoolean("Fuzzy");
        readCells(tag.getTagList("Crafting", NBT.TAG_COMPOUND), draft.crafting, true);
        readCells(tag.getTagList("Inputs", NBT.TAG_COMPOUND), draft.inputs, false);
        readCells(tag.getTagList("Outputs", NBT.TAG_COMPOUND), draft.outputs, false);
        return draft;
    }

    private static NBTTagList writeCells(ResourceAmount[] cells) {
        NBTTagList result = new NBTTagList();
        for (int i = 0; i < cells.length; i++) {
            ResourceAmount value = cells[i];
            if (value == null) continue;
            NBTTagCompound entry = ((RSKey) value.resource()).write();
            entry.setByte("Slot", (byte) i);
            entry.setLong("Count", value.amount());
            result.appendTag(entry);
        }
        return result;
    }

    private static void readCells(NBTTagList list, ResourceAmount[] cells, boolean crafting) {
        for (int i = 0; i < Math.min(list.tagCount(), cells.length); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            int index = entry.getByte("Slot");
            RSKey key = RSKey.read(entry);
            long count = entry.getLong("Count");
            if (index < 0 || index >= cells.length || key == null || count <= 0) continue;
            if (crafting ? key.isFluid() || count != 1 : count > RSPattern.limit(key)) continue;
            cells[index] = new ResourceAmount(key, count);
        }
    }
}
