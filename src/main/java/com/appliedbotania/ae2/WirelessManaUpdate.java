package com.appliedbotania.ae2;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import com.appliedbotania.BotaniaApplie;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import vazkii.botania.api.BotaniaAPI;

/** Server-to-owner availability for Botania's client-side equipment checks. No balance is spent here. */
public final class WirelessManaUpdate implements IMessage {

    private static final int KEEPALIVE = 40;
    private static final int EXPIRY = 100;
    private static final Map<EntityPlayer, WirelessManaUpdate> CLIENT = new WeakHashMap<>();

    record Offer(int slot, int binding, int amount) {}

    private int entityId;
    private int dimension;
    private List<Offer> offers;
    private int receivedAt;

    public WirelessManaUpdate() {}

    WirelessManaUpdate(int entityId, int dimension, List<Offer> offers) {
        this.entityId = entityId;
        this.dimension = dimension;
        this.offers = offers;
    }

    static boolean due(List<Offer> previous, List<Offer> current, int elapsed) {
        return !previous.equals(current) || !current.isEmpty() && (elapsed < 0 || elapsed >= KEEPALIVE);
    }

    @Override
    public void toBytes(ByteBuf out) {
        out.writeInt(entityId);
        out.writeInt(dimension);
        out.writeInt(offers.size());
        for (Offer offer : offers) {
            out.writeInt(offer.slot());
            out.writeInt(offer.binding());
            out.writeInt(offer.amount());
        }
    }

    @Override
    public void fromBytes(ByteBuf in) {
        entityId = in.readInt();
        dimension = in.readInt();
        int size = in.readInt();
        if (size < 0 || size > in.readableBytes() / 12) throw new IllegalArgumentException("Invalid mana offer count");
        offers = new ArrayList<>(size);
        for (int i = 0; i < size; i++) offers.add(new Offer(in.readInt(), in.readInt(), in.readInt()));
    }

    public static final class Handler implements IMessageHandler<WirelessManaUpdate, IMessage> {

        @Override
        public IMessage onMessage(WirelessManaUpdate message, MessageContext context) {
            BotaniaApplie.proxy.syncMana(message, context.netHandler);
            return null;
        }
    }

    public void apply(EntityPlayer player) {
        if (player == null || player.getEntityId() != entityId || player.dimension != dimension) return;
        receivedAt = player.ticksExisted;
        if (offers.isEmpty()) CLIENT.remove(player);
        else CLIENT.put(player, this);
    }

    static int simulate(ItemStack target, EntityPlayer player, int requested, boolean exact) {
        WirelessManaUpdate update = CLIENT.get(player);
        if (update == null) return 0;
        if (!update.valid(player.getEntityId(), player.dimension, player.ticksExisted - update.receivedAt)) {
            CLIENT.remove(player);
            return 0;
        }
        IInventory baubles = BotaniaAPI.internalHandler.getBaublesInventory(player);
        return update.available(requested, exact, offer -> {
            ItemStack stack = WirelessManaRequests.terminalAt(player, baubles, offer.slot());
            var handler = WirelessManaRequests.handler(stack);
            if (handler == null) return false;
            try {
                String key = handler.getEncryptionKey(stack);
                return key != null && !key.isEmpty()
                    && key.hashCode() == offer.binding()
                    && WirelessManaRequests.accepts(target, stack);
            } catch (RuntimeException unsupported) {
                return false;
            }
        });
    }

    boolean valid(int playerId, int playerDimension, int age) {
        return playerId == entityId && playerDimension == dimension && age >= 0 && age < EXPIRY;
    }

    int available(int requested, boolean exact, Predicate<Offer> usable) {
        int remaining = requested;
        for (Offer offer : offers) {
            if (offer.amount() <= 0 || !usable.test(offer)) continue;
            remaining -= Math.min(remaining, offer.amount());
            if (remaining == 0) return requested;
        }
        return exact ? 0 : requested - remaining;
    }
}
