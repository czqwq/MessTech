package com.refinedmods.refinedstorage.legacy.storage;

import net.minecraft.entity.player.EntityPlayer;

import com.refinedmods.refinedstorage.api.storage.Actor;

/** Storage histories retain the display name, never a reference to a player or their world. */
public record RSPlayerActor(String name) implements Actor {

    public static RSPlayerActor of(EntityPlayer player) {
        return new RSPlayerActor(player.getCommandSenderName());
    }

    @Override
    public String getName() {
        return name;
    }
}
