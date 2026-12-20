/* SPDX-License-Identifier: MIT */

package li.cil.oc2.storage;

import java.io.IOException;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import li.cil.oc2.Content;
import li.cil.oc2.OC2;
import li.cil.oc2.recipe.Recipes;

/** OC2 storage item references and wrench recovery. Recipe preview must never modify the original or its file. */
public final class MediaState {

    static final String BLOB = "oc2:blob";
    static final String CAPACITY = "oc2Capacity";
    static final String REVISION = "oc2:revision";
    static final String PREVIOUS = "oc2:previous";
    private static final String STATUS = "oc2:mediaState";
    private static final byte CORRUPT = 1;
    private static final byte STALE = 2;
    private static final byte ACKNOWLEDGED = 3;

    private MediaState() {}

    public static void initialize() {
        FMLCommonHandler.instance()
            .bus()
            .register(new MediaState());
    }

    private static boolean medium(ItemStack stack) {
        return switch (Content.id(stack)) {
            case "floppy", "flash_memory", "hard_drive_small", "hard_drive_medium", "hard_drive_large" -> true;
            default -> false;
        };
    }

    private static byte status(ItemStack stack) {
        return stack != null && stack.hasTagCompound() ? stack.getTagCompound()
            .getByte(STATUS) : 0;
    }

    public static boolean corrupted(ItemStack stack) {
        return status(stack) == CORRUPT;
    }

    public static boolean inconsistent(ItemStack stack) {
        return status(stack) == STALE;
    }

    static boolean acknowledged(ItemStack stack) {
        return status(stack) == ACKNOWLEDGED;
    }

    public static boolean needsRepair(ItemStack stack) {
        return corrupted(stack) || inconsistent(stack);
    }

    public static ItemStack reset(ItemStack stack) {
        if (!needsRepair(stack)) return null;
        ItemStack result = stack.copy();
        result.stackSize = 1;
        NBTTagCompound tag = result.getTagCompound();
        if (inconsistent(stack)) {
            tag.setByte(STATUS, ACKNOWLEDGED);
        } else {
            // Recreate from the original image, if present, only on the next successful mount.
            tag.removeTag(STATUS);
            tag.removeTag(BLOB);
            tag.removeTag(REVISION);
            tag.removeTag(PREVIOUS);
            tag.removeTag(CAPACITY);
            if (tag.hasNoTags()) result.setTagCompound(null);
        }
        return result;
    }

    static void flag(ItemStack stack, boolean stale) {
        tag(stack).setByte(STATUS, stale ? STALE : CORRUPT);
    }

    static void mounted(ItemStack stack, String id, long previous, long revision, int size) {
        NBTTagCompound data = tag(stack);
        data.setString(BLOB, id);
        data.setLong(PREVIOUS, previous);
        data.setLong(REVISION, revision);
        data.setInteger(CAPACITY, size);
        data.removeTag(STATUS);
    }

    private static NBTTagCompound tag(ItemStack stack) {
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        return stack.getTagCompound();
    }

    @SubscribeEvent
    public void crafted(PlayerEvent.ItemCraftedEvent event) {
        if (event.player.worldObj.isRemote || !medium(event.crafting)) return;
        ItemStack old = Recipes.replacedMedium(event.craftMatrix, event.crafting);
        if (old == null || !old.hasTagCompound()
            || !old.getTagCompound()
                .hasKey(BLOB, 8))
            return;
        String id = old.getTagCompound()
            .getString(BLOB);
        if (event.crafting.hasTagCompound() && id.equals(
            event.crafting.getTagCompound()
                .getString(BLOB)))
            return;
        try {
            WorldBlob.retire(WorldBlob.root(event.player.worldObj), old.getTagCompound());
        } catch (IOException e) {
            OC2.LOG.warn("Could not move replaced OC2 medium to the save's trash", e);
        }
    }
}
