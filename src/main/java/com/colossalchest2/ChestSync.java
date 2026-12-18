package com.colossalchest2;

import net.minecraft.nbt.NBTTagCompound;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** Deep slots are not vanilla container slots. Send their snapshots after FML opens the window. */
public final class ChestSync implements IMessage, IMessageHandler<ChestSync, IMessage> {

    static final int HEADER = -1, ROOM = -2;
    private int window, slot;
    private NBTTagCompound data;

    public ChestSync() {}

    ChestSync(int window, int slot, NBTTagCompound data) {
        this.window = window;
        this.slot = slot;
        this.data = data;
    }

    @Override
    public void toBytes(ByteBuf out) {
        out.writeByte(window);
        out.writeByte(slot);
        ByteBufUtils.writeTag(out, data);
    }

    @Override
    public void fromBytes(ByteBuf in) {
        window = in.readUnsignedByte();
        slot = in.readByte();
        data = ByteBufUtils.readTag(in);
    }

    @Override
    public IMessage onMessage(ChestSync message, MessageContext context) {
        ChestContainer chest = ColossalChests.proxy.openChest();
        if (chest != null) message.apply(chest.windowId, chest.snapshot);
        return null;
    }

    void apply(int currentWindow, ChestView snapshot) {
        if (window == currentWindow && data != null) snapshot.update(slot, data);
    }
}
