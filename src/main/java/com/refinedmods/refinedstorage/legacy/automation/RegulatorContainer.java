package com.refinedmods.refinedstorage.legacy.automation;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSFluids;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.menu.RSContainer;
import com.refinedmods.refinedstorage.legacy.menu.RSContext;

/** Vanilla container slots synchronize the edited upgrade. Filter clicks never consume a cursor stack. */
public final class RegulatorContainer extends RSContainer {

    private static final int MAX_FILTER_BYTES = 16 * 1024;

    public RegulatorContainer(RSContext context) {
        super(context);
        addPlayerSlots(8, 106);
    }

    RSKey key() {
        return RSRegulator.resource(context.held());
    }

    long amount() {
        return RSRegulator.amount(context.held());
    }

    @Override
    public void action(EntityPlayer player, String action, NBTTagCompound payload) {
        if (player != context.player || player.worldObj.isRemote || !context.valid()) return;
        ItemStack upgrade = context.held();
        if (!"regulator_upgrade".equals(RSContent.id(upgrade)) || upgrade.stackSize != 1) return;
        if ("clear".equals(action)) {
            RSRegulator.set(upgrade, null, 0);
            context.changed();
            return;
        }
        long target = payload.getLong("amount");
        if (target <= 0) return;
        ItemStack cursor = player.inventory.getItemStack();
        RSKey resource = switch (action) {
            case "item" -> RSKey.of(cursor);
            case "fluid" -> RSKey.of(RSFluids.contained(cursor));
            case "amount" -> key();
            case "drag" -> trustedGhost(player, payload.getCompoundTag("key"));
            default -> null;
        };
        if (resource == null || encodedSize(resource.write()) > MAX_FILTER_BYTES) return;
        ItemStack candidate = upgrade.copy();
        RSRegulator.set(candidate, resource, target);
        if (!fitsVanilla(candidate)) return;
        upgrade.setTagCompound(candidate.getTagCompound());
        context.changed();
    }

    private static RSKey trustedGhost(EntityPlayer player, NBTTagCompound payload) {
        if (encodedSize(payload) > MAX_FILTER_BYTES || payload.getInteger("meta") >= Short.MAX_VALUE) return null;
        RSKey key = RSKey.read(payload);
        if (key == null || !payload.hasKey("tag")) return key;
        if (matches(key, player.inventory.getItemStack())) return key;
        for (ItemStack stack : player.inventory.mainInventory) if (matches(key, stack)) return key;
        return null;
    }

    private static boolean matches(RSKey key, ItemStack stack) {
        return stack != null && key.equals(key.isFluid() ? RSKey.of(RSFluids.contained(stack)) : RSKey.of(stack));
    }

    @Override
    public void receive(String action, NBTTagCompound payload) {
        // The real hotbar slot is authoritative on both sides.
    }
}
