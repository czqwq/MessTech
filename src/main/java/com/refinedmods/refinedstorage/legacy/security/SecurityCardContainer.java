package com.refinedmods.refinedstorage.legacy.security;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.common.util.FakePlayer;

import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

/** The vanilla window button packet carries only a command. All card data comes from the current server slot. */
final class SecurityCardContainer extends Container {

    static final int RESET = 16;
    static final int PREVIOUS = 32;
    static final int NEXT = 33;
    static final int DENY_ALL = 34;
    static final int RESET_ALL = 35;
    static final int UNBIND = 36;
    private final EntityPlayer editor;
    private final int hotbar;
    private ItemStack expected;

    SecurityCardContainer(EntityPlayer editor, int hotbar) {
        this.editor = editor;
        this.hotbar = hotbar;
        expected = ItemStack.copyItemStack(held());
        // NetHandlerPlayServer updates whichever hotbar slot is selected when handling an item-use packet.
        for (int i = 0; i < 9; i++) {
            addSlotToContainer(new Slot(editor.inventory, i, i == hotbar ? 8 : -10000, 171) {

                @Override
                public boolean canTakeStack(EntityPlayer player) {
                    return false;
                }

                @Override
                public boolean isItemValid(ItemStack stack) {
                    return false;
                }
            });
        }
    }

    ItemStack held() {
        return hotbar >= 0 && hotbar < 9 ? editor.inventory.getStackInSlot(hotbar) : null;
    }

    @Override
    public boolean canInteractWith(EntityPlayer player) {
        ItemStack card = held();
        if (editor != player || player instanceof FakePlayer
            || !player.isEntityAlive()
            || player.inventory.currentItem != hotbar
            || !SecurityCards.card(card)) return false;
        // NetHandlerPlayServer copies the selected stack after opening, so compare the immutable snapshot.
        return player.worldObj.isRemote
            || ItemStack.areItemStacksEqual(expected, card) && RSAccess.validCard(card, SecurityCards.fallback(card));
    }

    @Override
    public boolean enchantItem(EntityPlayer player, int action) {
        if (player.worldObj.isRemote || player.openContainer != this || !canInteractWith(player)) return false;
        ItemStack card = held();
        Permission[] permissions = Permission.values();
        if (action >= 0 && action < permissions.length) {
            Permission permission = permissions[action];
            SecurityCards.set(card, permission, !SecurityCards.allowed(card, permission));
        } else if (action >= RESET && action < RESET + permissions.length) {
            SecurityCards.set(card, permissions[action - RESET], null);
        } else if (action == RESET_ALL) {
            SecurityCards.clear(card);
        } else if (action == DENY_ALL) {
            for (Permission permission : permissions) {
                SecurityCards.set(card, permission, false);
            }
        } else if (action == UNBIND && !SecurityCards.fallback(card)) {
            SecurityCards.unbind(card);
            player.inventory.markDirty();
            detectAndSendChanges();
            player.closeScreen();
            return true;
        } else if ((action == PREVIOUS || action == NEXT) && !SecurityCards.fallback(card)) {
            cyclePlayer(card, action == NEXT ? 1 : -1);
        } else {
            return false;
        }
        expected = card.copy();
        player.inventory.markDirty();
        detectAndSendChanges();
        return true;
    }

    private static void cyclePlayer(ItemStack card, int direction) {
        List<EntityPlayerMP> players = new ArrayList<>();
        for (Object candidate : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            if (candidate instanceof EntityPlayerMP online && !(online instanceof FakePlayer)) players.add(online);
        }
        if (players.isEmpty()) return;
        players.sort(Comparator.comparing(EntityPlayer::getCommandSenderName, String.CASE_INSENSITIVE_ORDER));
        UUID previous = SecurityCards.player(card);
        int next = direction > 0 ? 0 : players.size() - 1;
        for (int i = 0; i < players.size(); i++) {
            if (players.get(i)
                .getUniqueID()
                .equals(previous)) {
                next = Math.floorMod(i + direction, players.size());
                break;
            }
        }
        SecurityCards.bind(card, players.get(next));
    }

    @Override
    public ItemStack slotClick(int slot, int button, int mode, EntityPlayer player) {
        return null;
    }

    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int slot) {
        return null;
    }
}
