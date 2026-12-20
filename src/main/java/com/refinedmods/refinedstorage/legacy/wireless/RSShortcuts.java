package com.refinedmods.refinedstorage.legacy.wireless;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.util.ChatComponentTranslation;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.menu.RSMenu;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;

/** Allows a single terminal to be opened from the main inventory without changing the selected hotbar slot. */
public final class RSShortcuts implements IMessageHandler<RSShortcuts.Request, IMessage> {

    enum Terminal {

        GRID("wireless_grid"),
        PORTABLE("portable_grid"),
        MONITOR("wireless_autocrafting_monitor");

        final String id;
        private final String creative;

        Terminal(String id) {
            this.id = id;
            this.creative = "creative_" + id;
        }

        boolean matches(String itemId) {
            return id.equals(itemId) || creative.equals(itemId);
        }
    }

    private static final Terminal[] TYPES = Terminal.values();
    private static final Map<NetHandlerPlayServer, Terminal> PENDING = Collections.synchronizedMap(new WeakHashMap<>());
    private static SimpleNetworkWrapper channel;

    private RSShortcuts() {}

    public static void register(SimpleNetworkWrapper network, int discriminator) {
        channel = network;
        RSShortcuts handler = new RSShortcuts();
        network.registerMessage(handler, Request.class, discriminator, Side.SERVER);
        FMLCommonHandler.instance()
            .bus()
            .register(handler);
    }

    public static void clear() {
        PENDING.clear();
    }

    static void send(Terminal type) {
        Request request = new Request();
        request.type = type;
        channel.sendToServer(request);
    }

    /** The client specifies only the terminal type. The server chooses and locks the actual slot. */
    public static final class Request implements IMessage {

        private Terminal type;

        @Override
        public void fromBytes(ByteBuf buf) {
            int index = buf.readableBytes() == 1 ? buf.readUnsignedByte() : -1;
            type = index >= 0 && index < TYPES.length ? TYPES[index] : null;
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeByte(type.ordinal());
        }
    }

    @Override
    public IMessage onMessage(Request request, MessageContext context) {
        // Netty only coalesces requests. Inventory, energy and network checks run on the server thread.
        if (request.type != null) PENDING.put(context.getServerHandler(), request.type);
        return null;
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent tick) {
        if (tick.phase != TickEvent.Phase.END || !(tick.player instanceof EntityPlayerMP player)) return;
        NetHandlerPlayServer handler = player.playerNetServerHandler;
        if (handler == null || PENDING.isEmpty()) return;
        Terminal type = PENDING.remove(handler);
        if (type == null || handler.playerEntity != player
            || !handler.netManager.isChannelOpen()
            || !player.isEntityAlive()
            || player.isPlayerSleeping()
            || player.isUsingItem()
            || player.openContainer != player.inventoryContainer
            || player.inventory.getItemStack() != null) return;
        int slot = find(player.inventory.mainInventory, type);
        if (slot < 0) {
            String reason = slot == -1 ? "missing" : "multiple";
            String prefix = type == Terminal.PORTABLE ? "tile." : "item.";
            player.addChatMessage(
                new ChatComponentTranslation(
                    "refinedstorage.wireless." + reason,
                    new ChatComponentTranslation(prefix + "refinedstorage." + type.id + ".name")));
            return;
        }
        ItemStack stack = player.inventory.mainInventory[slot];
        if (type == Terminal.PORTABLE) RSMenu.openPortable(player, stack, slot);
        else RSWireless.open(player, stack, slot);
    }

    private static int find(ItemStack[] inventory, Terminal type) {
        int slot = -1;
        for (int i = 0; i < inventory.length; i++) {
            ItemStack candidate = inventory[i];
            if (candidate == null || !type.matches(RSContent.id(candidate))) continue;
            if (slot >= 0 || candidate.stackSize != 1) return -2;
            slot = i;
        }
        return slot;
    }
}
