package com.refinedmods.refinedstorage.legacy.matrix;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.craft.RSPattern;
import com.refinedmods.refinedstorage.legacy.menu.RSContext;

/** NEI describes alternatives. A real transfer still has to collect each unit on the server. */
final class MatrixTransfer {

    private static final int OPTIONS = 64;
    private static final int MAX_NEEDED = MatrixDraft.CRAFT * 64;

    private final RSContext context;
    private final RootStorage storage;
    private final Map<RSKey, Integer> local = new HashMap<>();

    MatrixTransfer(RSContext context) {
        this.context = context;
        this.storage = context.storage();
        for (ItemStack stack : context.player.inventory.mainInventory) count(stack);
        if (context.id.equals("crafting_grid")) {
            for (int i = 0; i < MatrixDraft.CRAFT; i++) count(context.node.getStackInSlot(i));
        }
    }

    private void count(ItemStack stack) {
        RSKey key = RSKey.of(stack);
        if (key != null && stack.stackSize > 0) local.merge(key, Math.min(MAX_NEEDED, stack.stackSize), Integer::sum);
    }

    private int available(RSKey key) {
        long network = storage == null ? 0 : storage.get(key);
        return (int) Math.min(MAX_NEEDED, network) + local.getOrDefault(key, 0);
    }

    /**
     * No arbitrary user-supplied tags reach third-party recipes or the stored template. A tagged
     * stack must already exist on this server with the exact registry name, raw metadata and NBT.
     */
    boolean trusted(RSKey key) {
        if (key == null) return false;
        NBTTagCompound raw = key.write();
        if ((raw.hasKey("tag") || raw.getInteger("meta") >= Short.MAX_VALUE) && available(key) == 0
            && !key.equals(RSKey.of(context.player.inventory.getItemStack()))) return false;
        return RSPattern.safe(key);
    }

    static NBTTagCompound crafting(List<? extends List<RSKey>> slots, int batches) {
        if (slots == null || slots.size() != MatrixDraft.CRAFT) return null;
        NBTTagList cells = new NBTTagList();
        for (List<RSKey> variants : slots) {
            if (variants == null || variants.size() > OPTIONS) return null;
            NBTTagCompound cell = new NBTTagCompound();
            NBTTagList options = new NBTTagList();
            for (RSKey key : variants) {
                if (key == null || key.isFluid()) return null;
                options.appendTag(key.write());
            }
            cell.setTag("Options", options);
            cells.appendTag(cell);
        }
        NBTTagCompound payload = new NBTTagCompound();
        payload.setTag("Cells", cells);
        payload.setInteger("Batches", Math.max(1, Math.min(64, batches)));
        return payload;
    }

    IngredientPlan select(NBTTagCompound payload) {
        NBTTagList cells = payload.getTagList("Cells", NBT.TAG_COMPOUND);
        if (cells.tagCount() != MatrixDraft.CRAFT) return null;
        List<List<RSKey>> choices = new ArrayList<>();
        for (int i = 0; i < MatrixDraft.CRAFT; i++) {
            NBTTagList options = cells.getCompoundTagAt(i)
                .getTagList("Options", NBT.TAG_COMPOUND);
            if (options.tagCount() > OPTIONS) return null;
            List<RSKey> keys = new ArrayList<>();
            for (int j = 0; j < options.tagCount(); j++) {
                RSKey key = RSKey.read(options.getCompoundTagAt(j));
                if (key != null && !key.isFluid() && trusted(key)) keys.add(key);
            }
            if (options.tagCount() > 0 && keys.isEmpty()) return null;
            if (context.id.equals("crafting_grid")) {
                RSKey existing = RSKey.of(context.node.getStackInSlot(i));
                if (existing != null && keys.remove(existing)) keys.add(0, existing);
            }
            choices.add(keys);
        }
        boolean pattern = context.id.equals("pattern_grid");
        int batches = payload.hasKey("Batches") ? payload.getInteger("Batches") : payload.getBoolean("Max") ? 64 : 1;
        return IngredientPlan.choose(choices, this::available, pattern ? 1 : batches, pattern);
    }

    static NBTTagCompound processing(List<ResourceAmount> inputs, List<ResourceAmount> outputs) {
        NBTTagList in = processingSide(inputs);
        NBTTagList out = processingSide(outputs);
        if (in == null || out == null) return null;
        NBTTagCompound payload = new NBTTagCompound();
        payload.setTag("Inputs", in);
        payload.setTag("Outputs", out);
        return payload;
    }

    private static NBTTagList processingSide(List<ResourceAmount> values) {
        if (values == null || values.isEmpty() || values.size() > MatrixDraft.SIDE) return null;
        NBTTagList list = new NBTTagList();
        for (ResourceAmount value : values) {
            if (value == null || !(value.resource() instanceof RSKey key) || value.amount() > RSPattern.limit(key)) {
                return null;
            }
            NBTTagCompound entry = key.write();
            entry.setLong("Count", value.amount());
            list.appendTag(entry);
        }
        return list;
    }

    boolean setProcessing(MatrixDraft draft, NBTTagCompound payload) {
        draft.processing = true;
        draft.clear();
        return readSide(payload.getTagList("Inputs", NBT.TAG_COMPOUND), draft.inputs)
            && readSide(payload.getTagList("Outputs", NBT.TAG_COMPOUND), draft.outputs);
    }

    private boolean readSide(NBTTagList list, ResourceAmount[] values) {
        if (list.tagCount() < 1 || list.tagCount() > values.length) return false;
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            RSKey key = RSKey.read(entry);
            long count = entry.getLong("Count");
            if (!trusted(key) || count < 1 || count > RSPattern.limit(key)) return false;
            values[i] = new ResourceAmount(key, count);
        }
        return true;
    }
}
