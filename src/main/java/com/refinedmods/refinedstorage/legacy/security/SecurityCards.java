package com.refinedmods.refinedstorage.legacy.security;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.refinedmods.refinedstorage.api.network.security.SecurityPolicy;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

/** Only the physical card in the manager holds a policy. Carrying or editing a spare card confers no permissions. */
final class SecurityCards {

    private static final String TAG = "RSCard";
    private static final String MOST = "PlayerMost";
    private static final String LEAST = "PlayerLeast";
    private static final String NAME = "PlayerName";
    private static final String MODIFIED = "Modified";
    private static final String ALLOWED = "Allowed";

    private SecurityCards() {}

    static boolean card(ItemStack stack) {
        if (stack == null || stack.stackSize != 1) return false;
        String id = RSContent.id(stack);
        return "security_card".equals(id) || "fallback_security_card".equals(id);
    }

    static boolean fallback(ItemStack stack) {
        return "fallback_security_card".equals(RSContent.id(stack));
    }

    private static NBTTagCompound read(ItemStack stack) {
        return stack != null && stack.hasTagCompound() ? stack.getTagCompound()
            .getCompoundTag(TAG) : null;
    }

    private static NBTTagCompound edit(ItemStack stack) {
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        NBTTagCompound root = stack.getTagCompound();
        if (!root.hasKey(TAG, 10)) root.setTag(TAG, new NBTTagCompound());
        return root.getCompoundTag(TAG);
    }

    static UUID player(ItemStack stack) {
        NBTTagCompound card = read(stack);
        if (card == null || !card.hasKey(MOST, 4) || !card.hasKey(LEAST, 4)) return null;
        return new UUID(card.getLong(MOST), card.getLong(LEAST));
    }

    static String name(ItemStack stack) {
        NBTTagCompound card = read(stack);
        return card == null ? "" : card.getString(NAME);
    }

    static void bind(ItemStack stack, EntityPlayer player) {
        bind(
            stack,
            player.getUniqueID(),
            player.getGameProfile()
                .getName());
    }

    static void bind(ItemStack stack, UUID id, String name) {
        NBTTagCompound card = edit(stack);
        card.setLong(MOST, id.getMostSignificantBits());
        card.setLong(LEAST, id.getLeastSignificantBits());
        card.setString(NAME, name);
    }

    /** RS2 stores the bound player separately from the permission overrides. */
    static void clear(ItemStack stack) {
        NBTTagCompound card = read(stack);
        if (card == null) return;
        card.removeTag(MODIFIED);
        card.removeTag(ALLOWED);
        if (card.hasNoTags()) unbind(stack);
    }

    static void unbind(ItemStack stack) {
        if (!stack.hasTagCompound()) return;
        NBTTagCompound tag = stack.getTagCompound();
        tag.removeTag(TAG);
        if (tag.hasNoTags()) stack.setTagCompound(null);
    }

    static boolean modified(ItemStack stack, Permission permission) {
        NBTTagCompound card = read(stack);
        return card != null && (card.getInteger(MODIFIED) & permission.bit) != 0;
    }

    static boolean allowed(ItemStack stack, Permission permission) {
        // BuiltinPermission.isAllowedByDefault in RS2 allows every unmodified permission.
        NBTTagCompound card = read(stack);
        return card == null || (card.getInteger(MODIFIED) & permission.bit) == 0
            || (card.getInteger(ALLOWED) & permission.bit) != 0;
    }

    static void set(ItemStack stack, Permission permission, Boolean allowed) {
        NBTTagCompound card = edit(stack);
        int changed = card.getInteger(MODIFIED) & ~permission.bit;
        int enabled = card.getInteger(ALLOWED) & ~permission.bit;
        if (allowed != null) {
            changed |= permission.bit;
            if (allowed) enabled |= permission.bit;
        }
        card.setInteger(MODIFIED, changed);
        card.setInteger(ALLOWED, enabled);
    }

    static SecurityPolicy policy(ItemStack stack) {
        Set<com.refinedmods.refinedstorage.api.network.security.Permission> granted = new HashSet<>();
        for (Permission permission : Permission.values()) {
            if (allowed(stack, permission)) granted.add(permission);
        }
        return new SecurityPolicy(granted);
    }
}
