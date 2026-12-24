package com.refinedmods.refinedstorage.legacy.craft.patterns;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.Function;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;
import net.minecraftforge.fluids.FluidContainerRegistry;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RSKey;

/**
 * Persist the two matrices by slot. Crafting needs the shape, and processing
 * patterns can be opened in the pattern grid again without losing their page or empty slots.
 */
public record PatternData(UUID id, boolean processing, boolean fuzzy, ResourceAmount[] inputs, ResourceAmount[] outputs,
    String[] tags) {

    public static final String TAG = "RS2Pattern";
    public static final int CRAFTING_SLOTS = 9;
    public static final int PROCESSING_SLOTS = 81;
    public static final int MAX_CHOICES = 16;
    private static final byte VERSION = 1;
    // Older clients must not silently drop a strict slot override on a fuzzy processing pattern.
    private static final byte TAGGED_VERSION = 2;
    private static final int MAX_BYTES = 128 * 1024;
    private static final int MAX_COMPRESSED_BYTES = 24 * 1024;
    private static final int MAX_DEPTH = 32;

    public PatternData(UUID id, boolean processing, boolean fuzzy, ResourceAmount[] inputs, ResourceAmount[] outputs) {
        this(id, processing, fuzzy, inputs, outputs, defaults(inputs.length));
    }

    private static String[] defaults(int length) {
        String[] result = new String[length];
        Arrays.fill(result, "");
        return result;
    }

    static boolean validTag(String name) {
        if (name.isEmpty() || name.length() > 128) return false;
        for (int i = 0; i < name.length(); i++) {
            if (Character.isISOControl(name.charAt(i)) || name.charAt(i) == '\u00a7') return false;
        }
        return true;
    }

    public static long limit(RSKey key) {
        if (key == null) return 0;
        return key.isFluid() ? 64L * FluidContainerRegistry.BUCKET_VOLUME : key.limit();
    }

    /** A pattern must not recursively embed other encoded patterns as ingredients or products. */
    public static boolean safe(RSKey key) {
        if (key == null) return false;
        NBTTagCompound serialized = key.write();
        return !nestedPattern(serialized) && fits(serialized);
    }

    private static boolean nestedPattern(NBTTagCompound key) {
        return key.getCompoundTag("tag")
            .hasKey(TAG);
    }

    public static UUID id(NBTTagCompound tag) {
        if (tag == null || !tag.hasKey("version", NBT.TAG_BYTE)
            || (tag.getByte("version") != VERSION && tag.getByte("version") != TAGGED_VERSION)
            || !tag.hasKey("most", NBT.TAG_LONG)
            || !tag.hasKey("least", NBT.TAG_LONG)) return null;
        long most = tag.getLong("most");
        long least = tag.getLong("least");
        return most == 0 && least == 0 ? null : new UUID(most, least);
    }

    public static PatternData read(NBTTagCompound tag) {
        return read(tag, RSKey::read);
    }

    static PatternData read(NBTTagCompound tag, Function<NBTTagCompound, RSKey> decoder) {
        UUID id = id(tag);
        if (id == null || !flag(tag, "processing") || !flag(tag, "fuzzy")) return null;
        boolean processing = tag.getBoolean("processing");
        boolean tagged = tag.getByte("version") == TAGGED_VERSION;
        if (tagged && !processing) return null;
        String[] tags = defaults(processing ? PROCESSING_SLOTS : CRAFTING_SLOTS);
        ResourceAmount[] inputs = readSlots(tag, "inputs", tags.length, processing, tagged ? tags : null, decoder);
        if (inputs == null) return null;
        ResourceAmount[] outputs = readSlots(
            tag,
            "outputs",
            processing ? PROCESSING_SLOTS : 1,
            processing,
            null,
            decoder);
        if (outputs == null) return null;
        return new PatternData(id, processing, tag.getBoolean("fuzzy"), inputs, outputs, tags);
    }

    private static boolean flag(NBTTagCompound tag, String key) {
        return tag.hasKey(key, NBT.TAG_BYTE) && (tag.getByte(key) == 0 || tag.getByte(key) == 1);
    }

    private static ResourceAmount[] readSlots(NBTTagCompound tag, String name, int size, boolean processing,
        String[] tags, Function<NBTTagCompound, RSKey> decoder) {
        if (!tag.hasKey(name, NBT.TAG_LIST)) return null;
        NBTTagList list = tag.getTagList(name, NBT.TAG_COMPOUND);
        if (list.tagCount() == 0 || list.tagCount() > size) return null;
        ResourceAmount[] slots = new ResourceAmount[size];
        for (int i = 0; i < list.tagCount(); ++i) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            if (!entry.hasKey("slot", NBT.TAG_BYTE) || !entry.hasKey("amount", NBT.TAG_LONG)
                || !entry.hasKey("key", NBT.TAG_COMPOUND)) return null;
            int slot = entry.getByte("slot");
            if (slot < 0 || slot >= size || slots[slot] != null) return null;
            NBTTagCompound serialized = entry.getCompoundTag("key");
            if (nestedPattern(serialized)) return null;
            RSKey key = decoder.apply(serialized);
            long amount = entry.getLong("amount");
            if (key == null || amount < 1) return null;
            if (entry.hasKey("ore")) {
                if (tags == null || key.isFluid() || !entry.hasKey("ore", NBT.TAG_STRING)) return null;
                String oreName = entry.getString("ore");
                if (!validTag(oreName)) return null;
                tags[slot] = oreName;
            }
            if (processing) {
                if (amount > limit(key)) return null;
            } else if (key.isFluid() || (size == CRAFTING_SLOTS ? amount != 1 : amount > Integer.MAX_VALUE)) {
                return null;
            }
            slots[slot] = new ResourceAmount(key, amount);
        }
        return slots;
    }

    public NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        if (tags.length != inputs.length) return null;
        boolean tagged = false;
        for (int slot = 0; slot < tags.length; slot++) {
            String name = tags[slot];
            if (name == null || name.isEmpty()) continue;
            if (!processing || inputs[slot] == null || ((RSKey) inputs[slot].resource()).isFluid() || !validTag(name)) {
                return null;
            }
            tagged = true;
        }
        tag.setByte("version", tagged ? TAGGED_VERSION : VERSION);
        tag.setLong("most", id.getMostSignificantBits());
        tag.setLong("least", id.getLeastSignificantBits());
        tag.setBoolean("processing", processing);
        tag.setBoolean("fuzzy", fuzzy);
        tag.setTag("inputs", writeSlots(inputs, tags));
        tag.setTag("outputs", writeSlots(outputs, null));
        NBTTagCompound item = new NBTTagCompound();
        item.setTag(TAG, tag);
        return fits(item) ? item : null;
    }

    private static NBTTagList writeSlots(ResourceAmount[] slots, String[] tags) {
        NBTTagList list = new NBTTagList();
        for (int i = 0; i < slots.length; ++i) {
            ResourceAmount amount = slots[i];
            if (amount == null) continue;
            NBTTagCompound entry = new NBTTagCompound();
            entry.setByte("slot", (byte) i);
            entry.setLong("amount", amount.amount());
            entry.setTag("key", ((RSKey) amount.resource()).write());
            if (tags != null && tags[i] != null && !tags[i].isEmpty()) entry.setString("ore", tags[i]);
            list.appendTag(entry);
        }
        return list;
    }

    // PacketBuffer.writeNBTTagCompoundToBuffer writes a signed short for the compressed item tag.
    // Bound the uncompressed size too, including tags repeated over multiple processing pages.
    public static boolean fits(NBTTagCompound tag) {
        if (tag == null || !withinDepth(tag, 0)) return false;
        try {
            SizeLimit counter = new SizeLimit();
            CompressedStreamTools.write(tag, new DataOutputStream(counter));
            return counter.bytes < MAX_COMPRESSED_BYTES - 1024
                || CompressedStreamTools.compress(tag).length <= MAX_COMPRESSED_BYTES;
        } catch (IOException ignored) {
            return false;
        }
    }

    private static boolean withinDepth(NBTBase tag, int depth) {
        if (depth > MAX_DEPTH) return false;
        if (tag instanceof NBTTagCompound compound) {
            for (String key : compound.func_150296_c()) {
                if (!withinDepth(compound.getTag(key), depth + 1)) return false;
            }
        } else if (tag instanceof NBTTagList list) {
            if (list.func_150303_d() == NBT.TAG_COMPOUND) {
                for (int i = 0; i < list.tagCount(); ++i) {
                    if (!withinDepth(list.getCompoundTagAt(i), depth + 1)) return false;
                }
            } else if (list.func_150303_d() == NBT.TAG_LIST) {
                // 1.7.10 has no generic indexed NBT list getter.
                NBTTagList copy = (NBTTagList) list.copy();
                while (copy.tagCount() > 0) {
                    if (!withinDepth(copy.removeTag(copy.tagCount() - 1), depth + 1)) return false;
                }
            }
        }
        return true;
    }

    private static final class SizeLimit extends OutputStream {

        private int bytes;

        @Override
        public void write(int value) throws IOException {
            if (++bytes > MAX_BYTES) throw new IOException("Pattern exceeds item NBT budget");
        }

        @Override
        public void write(byte[] buffer, int offset, int length) throws IOException {
            if (length > MAX_BYTES - bytes) throw new IOException("Pattern exceeds item NBT budget");
            bytes += length;
        }
    }
}
