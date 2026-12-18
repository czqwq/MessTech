package com.MessTech.common.pattern;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

import com.MessTech.common.machine.hatch.WirelessBeamlineUtil;

import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** Loaded positions only; instance UUIDs keep replacement blocks from inheriting bindings. */
public final class PatternLink {

    public final WirelessBeamlineUtil.Target position;
    public final UUID identity;

    public PatternLink(WirelessBeamlineUtil.Target position, UUID identity) {
        this.position = position;
        this.identity = identity;
    }

    public NBTTagCompound save() {
        NBTTagCompound tag = new NBTTagCompound();
        WirelessBeamlineUtil.writeTarget(tag, position);
        tag.setString("identity", identity.toString());
        return tag;
    }

    public static PatternLink load(NBTTagCompound tag) {
        var position = WirelessBeamlineUtil.readTarget(tag);
        try {
            return position == null ? null : new PatternLink(position, UUID.fromString(tag.getString("identity")));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public static PatternLink of(IGregTechTileEntity base, UUID identity) {
        return new PatternLink(WirelessBeamlineUtil.targetOf(base), identity);
    }

    public Object resolve() {
        TileEntity tile = WirelessBeamlineUtil.resolve(position);
        return tile instanceof IGregTechTileEntity base && !base.isDead() ? base.getMetaTileEntity() : null;
    }

    public boolean matches(IGregTechTileEntity base, UUID id) {
        return identity.equals(id) && position.equals(WirelessBeamlineUtil.targetOf(base));
    }

    public static boolean stick(ItemStack stack) {
        return ItemList.Tool_DataStick.isStackEqual(stack, false, true);
    }

    public static void message(EntityPlayer player, String key) {
        player.addChatMessage(new net.minecraft.util.ChatComponentTranslation(key));
    }

    public String coordinates() {
        return position.dimension + ": " + position.x + ", " + position.y + ", " + position.z;
    }
}
