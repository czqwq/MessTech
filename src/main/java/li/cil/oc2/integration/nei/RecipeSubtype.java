/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.nei;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import li.cil.oc2.Content;
import li.cil.oc2.media.MediaImages;

/** OC2's JEI subtype rules, without changing damage, item serialization or the NBT kept in NEI bookmarks. */
final class RecipeSubtype {

    private RecipeSubtype() {}

    static boolean same(ItemStack a, ItemStack b) {
        return a != null && b != null
            && a.isItemEqual(b)
            && same(Content.id(a), a.getTagCompound(), b.getTagCompound());
    }

    static boolean same(String kind, NBTTagCompound a, NBTTagCompound b) {
        if (Content.media(kind)) return image(a).equals(image(b));
        if (!"computer".equals(kind) && !"robot".equals(kind)) return true;
        boolean robot = "robot".equals(kind);
        NBTTagCompound left = hardware(a, robot);
        return left != null && left.equals(hardware(b, robot));
    }

    private static String image(NBTTagCompound tag) {
        if (tag == null || !tag.hasKey("oc2Image", 8)) return "";
        String id = tag.getString("oc2Image");
        MediaImages.Descriptor info = MediaImages.describe(id);
        return info == null ? id : info.id;
    }

    static boolean installedImagesAvailable(NBTTagList slots) {
        for (int i = 0; i < slots.tagCount(); ++i) {
            String id = slots.getCompoundTagAt(i)
                .getCompoundTag("tag")
                .getString("oc2Image");
            if (!id.isEmpty() && !MediaImages.available(id)) return false;
        }
        return true;
    }

    /** A recipe or bookmark must never give another stack a live disk's file identity. */
    static ItemStack displayMedium(ItemStack stack) {
        ItemStack copy = stack.copy();
        NBTTagCompound tag = copy.getTagCompound();
        if (tag != null) {
            tag.removeTag("oc2:blob");
            tag.removeTag("oc2:revision");
            tag.removeTag("oc2:previous");
            if (tag.hasNoTags()) copy.setTagCompound(null);
        }
        return copy;
    }

    // Slot ordering in the list, machine charge, writable-volume UUIDs and the robot's cargo are not recipe inputs.
    private static NBTTagCompound hardware(NBTTagCompound data, boolean robot) {
        NBTTagCompound slots = new NBTTagCompound();
        if (data == null) return slots;
        if (robot) {
            if (data.hasKey("Robot") && !data.hasKey("Robot", 10)) return null;
            data = data.getCompoundTag("Robot");
        }
        if (!data.hasKey("Hardware")) return slots;
        if (!data.hasKey("Hardware", 9)) return null;
        NBTTagList parts = (NBTTagList) data.getTag("Hardware");
        int size = robot ? 12 : 14;
        if (parts.tagCount() > size || parts.tagCount() > 0 && parts.func_150303_d() != 10) return null;
        for (int i = 0; i < parts.tagCount(); ++i) {
            NBTTagCompound part = parts.getCompoundTagAt(i);
            int slot = part.getByte("Slot") & 255;
            String key = Integer.toString(slot);
            if (!part.hasKey("Slot", 1) || !part.hasKey("id", 2)
                || !part.hasKey("Count", 1)
                || part.getByte("Count") != 1
                || !part.hasKey("Damage", 2)
                || slot >= size
                || slots.hasKey(key)
                || part.hasKey("tag") && !part.hasKey("tag", 10)) return null;
            NBTTagCompound component = new NBTTagCompound();
            component.setShort("id", part.getShort("id"));
            component.setShort("Damage", part.getShort("Damage"));
            component.setString("image", image(part.getCompoundTag("tag")));
            slots.setTag(key, component);
        }
        return slots;
    }
}
