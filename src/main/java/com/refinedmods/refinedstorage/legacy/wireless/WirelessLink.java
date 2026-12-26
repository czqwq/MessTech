package com.refinedmods.refinedstorage.legacy.wireless;

import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.Constants.NBT;

/**
 * Legacy equivalent of the global position on a network-bound stack. Each placement gets its own identity so
 * replacing a receiver or a bound cable at the same coordinates cannot silently redirect existing links.
 * Network cards also carry the UUID of the player who bound them for permission checks after logout.
 */
record WirelessLink(int dimension, int x, int y, int z, UUID identity, UUID binder) {

    static WirelessLink create(NBTTagCompound nodeData, int dimension, int x, int y, int z, UUID binder) {
        UUID identity = getId(nodeData, "Wireless");
        if (identity == null) {
            identity = UUID.randomUUID();
            putId(nodeData, "Wireless", identity);
        }
        return new WirelessLink(dimension, x, y, z, identity, binder);
    }

    boolean matches(NBTTagCompound nodeData) {
        return identity.equals(getId(nodeData, "Wireless"));
    }

    NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Dimension", dimension);
        tag.setInteger("X", x);
        tag.setInteger("Y", y);
        tag.setInteger("Z", z);
        putId(tag, "Target", identity);
        if (binder != null) putId(tag, "Binder", binder);
        return tag;
    }

    static WirelessLink read(NBTTagCompound tag, boolean card) {
        if (tag == null || !tag.hasKey("Dimension", NBT.TAG_INT)
            || !tag.hasKey("X", NBT.TAG_INT)
            || !tag.hasKey("Y", NBT.TAG_INT)
            || !tag.hasKey("Z", NBT.TAG_INT)) return null;
        int x = tag.getInteger("X");
        int y = tag.getInteger("Y");
        int z = tag.getInteger("Z");
        // A card can be read while its destination is unloaded. RSNode.at checks the real world before use.
        if (y < 0 || y >= 1024 || x < -30000000 || x >= 30000000 || z < -30000000 || z >= 30000000) return null;
        if (!card && (tag.hasKey("BinderMost") || tag.hasKey("BinderLeast"))) return null;
        UUID identity = getId(tag, "Target");
        UUID binder = getId(tag, "Binder");
        if (identity == null || card != (binder != null)) return null;
        return new WirelessLink(tag.getInteger("Dimension"), x, y, z, identity, binder);
    }

    private static void putId(NBTTagCompound tag, String prefix, UUID id) {
        tag.setLong(prefix + "Most", id.getMostSignificantBits());
        tag.setLong(prefix + "Least", id.getLeastSignificantBits());
    }

    private static UUID getId(NBTTagCompound tag, String prefix) {
        if (!tag.hasKey(prefix + "Most", NBT.TAG_LONG) || !tag.hasKey(prefix + "Least", NBT.TAG_LONG)) return null;
        return new UUID(tag.getLong(prefix + "Most"), tag.getLong(prefix + "Least"));
    }
}
