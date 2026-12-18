package com.appliedbotania.ae2;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.FakePlayer;

import com.appliedbotania.ae2.WirelessManaUpdate.Offer;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.config.SecurityPermissions;
import appeng.api.features.IWirelessTermHandler;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.helpers.WirelessTerminalGuiObject;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerLoggedOutEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import vazkii.botania.api.BotaniaAPI;
import vazkii.botania.api.mana.IManaItem;

public final class WirelessManaRequests {

    private static final double COST = .5;
    private static final int SCAN_INTERVAL = 10;
    private static final Map<EntityPlayer, State> PLAYERS = new WeakHashMap<>();
    private final SimpleNetworkWrapper channel = NetworkRegistry.INSTANCE.newSimpleChannel("appliedbotania");

    private WirelessManaRequests() {
        channel.registerMessage(WirelessManaUpdate.Handler.class, WirelessManaUpdate.class, 0, Side.CLIENT);
    }

    public static void register() {
        FMLCommonHandler.instance()
            .bus()
            .register(new WirelessManaRequests());
    }

    // Keep only slot numbers between checks. Every server request revalidates the live stack, grid and player.
    private static final class State {

        final List<Integer> terminals = new ArrayList<>();
        final BitSet changedBaubles = new BitSet();
        int round = Integer.MIN_VALUE;
        int dimension;
        List<Offer> sent = Collections.emptyList();
        int sentAt;

        void scan(EntityPlayer player, IInventory baubles) {
            int current = Math.floorDiv(player.ticksExisted + player.getEntityId(), SCAN_INTERVAL);
            if (round == current && dimension == player.dimension) return;
            if (dimension != player.dimension) sent = Collections.emptyList();
            dimension = player.dimension;
            round = current;
            terminals.clear();
            for (int i = 0; i < player.inventory.getSizeInventory(); i++) {
                if (handler(player.inventory.getStackInSlot(i)) != null) terminals.add(i);
            }
            if (baubles == null) return;
            for (int i = 0; i < baubles.getSizeInventory(); i++) {
                if (handler(baubles.getStackInSlot(i)) != null) terminals.add(~i);
            }
        }

        void syncBaubles(EntityPlayer player) {
            if (changedBaubles.isEmpty()) return;
            IInventory baubles = BotaniaAPI.internalHandler.getBaublesInventory(player);
            for (int i = changedBaubles.nextSetBit(0); i >= 0; i = changedBaubles.nextSetBit(i + 1)) {
                if (handler(terminalAt(player, baubles, ~i)) != null)
                    BotaniaAPI.internalHandler.sendBaubleUpdatePacket(player, i);
            }
            changedBaubles.clear();
        }
    }

    @SubscribeEvent
    public void logout(PlayerLoggedOutEvent event) {
        PLAYERS.remove(event.player);
    }

    @SubscribeEvent
    public void tick(TickEvent.PlayerTickEvent event) {
        if (event.side != Side.SERVER || event.phase != TickEvent.Phase.END
            || !(event.player instanceof EntityPlayerMP player)
            || player instanceof FakePlayer
            || (player.ticksExisted + player.getEntityId()) % SCAN_INTERVAL != 0) return;
        State state = PLAYERS.computeIfAbsent(player, key -> new State());
        state.syncBaubles(player);
        List<Draw> supplies = plan(null, player, state, Integer.MAX_VALUE, true);
        if (supplies.isEmpty() && state.sent.isEmpty()) return;
        List<Offer> next = new ArrayList<>(supplies.size());
        for (Draw draw : supplies) {
            int slot = draw.baubleSlot >= 0 ? ~draw.baubleSlot : draw.terminal.getInventorySlot();
            next.add(new Offer(slot, draw.binding, draw.amount));
        }
        if (!WirelessManaUpdate.due(state.sent, next, player.ticksExisted - state.sentAt)) return;
        channel.sendTo(new WirelessManaUpdate(player.getEntityId(), player.dimension, next), player);
        state.sent = next;
        state.sentAt = player.ticksExisted;
    }

    static IWirelessTermHandler handler(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0 || !stack.hasTagCompound()) return null;
        try {
            return AEApi.instance()
                .registries()
                .wireless()
                .getWirelessTerminalHandler(stack);
        } catch (RuntimeException unsupported) {
            return null;
        }
    }

    // Nonnegative slots refer to the player's inventory. The complement encodes a bauble slot.
    static ItemStack terminalAt(EntityPlayer player, IInventory baubles, int slot) {
        IInventory inventory = slot < 0 ? baubles : player.inventory;
        int index = slot < 0 ? ~slot : slot;
        return inventory == null || index >= inventory.getSizeInventory() ? null : inventory.getStackInSlot(index);
    }

    static boolean accepts(ItemStack target, ItemStack terminal) {
        return target != terminal
            && (!(target.getItem() instanceof IManaItem item) || item.canReceiveManaFromItem(target, terminal));
    }

    // Keep a receipt per actual cell. An EXTRACT-only player cannot refund via the normal INSERT path.
    static final class Draw extends PlayerSource {

        final WirelessTerminalGuiObject terminal;
        final ManaNetworkAccess network;
        final IStorageGrid storage;
        final int baubleSlot;
        final boolean exact;
        final Map<ManaCellInventory, Long> debits = new IdentityHashMap<>();
        int binding;
        int amount;
        long simulated;

        Draw(EntityPlayer player, WirelessTerminalGuiObject terminal, IGrid grid, int baubleSlot, boolean exact) {
            super(player, terminal);
            this.terminal = terminal;
            this.storage = grid.getCache(IStorageGrid.class);
            this.network = new ManaNetworkAccess(storage, this);
            this.baubleSlot = baubleSlot;
            this.exact = exact;
        }

        void finish(boolean success) {
            long returned = 0;
            for (var debit : debits.entrySet()) {
                debit.getKey()
                    .finishDraw(debit.getValue(), success);
                returned += debit.getValue();
            }
            if (!success && returned > 0) storage.postAlterationOfStoredItems(
                ManaStorageChannel.INSTANCE,
                Collections.singletonList(new ManaStack(returned)),
                this);
        }

        boolean pay(State state) {
            try {
                if (terminal.extractAEPower(COST, Actionable.MODULATE, PowerMultiplier.ONE) < COST) return false;
                // Multiple equipment pieces can draw from the same terminal in a single tick.
                if (baubleSlot >= 0) state.changedBaubles.set(baubleSlot);
                return true;
            } catch (RuntimeException unsupported) {
                return false;
            }
        }
    }

    // A null target collects one independent, simulated offer per grid for the local client.
    private static List<Draw> plan(ItemStack target, EntityPlayer player, State state, int amount, boolean exact) {
        IInventory baubles = BotaniaAPI.internalHandler.getBaublesInventory(player);
        state.scan(player, baubles);
        if (state.terminals.isEmpty()) return Collections.emptyList();
        List<Draw> plan = new ArrayList<>();
        Set<IGrid> visited = new HashSet<>();
        int remaining = amount;
        for (int position : state.terminals) {
            boolean accessory = position < 0;
            int slot = accessory ? ~position : position;
            ItemStack stack = terminalAt(player, baubles, position);
            try {
                var handler = handler(stack);
                if (handler == null || target != null && !accepts(target, stack)) continue;
                String key = handler.getEncryptionKey(stack);
                if (key == null || key.isEmpty()) continue;
                var terminal = new WirelessTerminalGuiObject(
                    handler,
                    stack,
                    player,
                    player.worldObj,
                    slot,
                    accessory ? 1 : 0,
                    Integer.MIN_VALUE);
                IGrid grid = terminal.getGrid();
                if (grid == null || visited.contains(grid) || !terminal.rangeCheck()) continue;
                var node = terminal.getActionableNode();
                if (node == null || !node.isActive()
                    || terminal.extractAEPower(COST, Actionable.SIMULATE, PowerMultiplier.ONE) < COST) continue;
                ISecurityGrid security = grid.getCache(ISecurityGrid.class);
                if (!security.hasPermission(player, SecurityPermissions.EXTRACT)) continue;
                Draw draw = new Draw(player, terminal, grid, accessory ? slot : -1, exact);
                draw.binding = key.hashCode();
                draw.amount = (int) draw.network.extract(remaining, Actionable.SIMULATE);
                // Only include storage that supports returning the debit to its original cell.
                if (draw.amount <= 0 || exact && draw.simulated != draw.amount) continue;
                visited.add(grid);
                plan.add(draw);
                if (target != null) {
                    remaining -= draw.amount;
                    if (remaining == 0) break;
                }
            } catch (RuntimeException unsupported) {
                // A stale binding or third-party terminal must not prevent other terminals from being tried.
            }
        }
        return plan;
    }

    public static int request(ItemStack target, EntityPlayer player, int amount, boolean remove, boolean exact) {
        if (target == null || player == null || player.worldObj == null || amount <= 0) return 0;
        if (player.worldObj.isRemote) return remove ? 0 : WirelessManaUpdate.simulate(target, player, amount, exact);
        State state = PLAYERS.computeIfAbsent(player, key -> new State());
        List<Draw> plan = plan(target, player, state, amount, exact);
        int remaining = amount;
        for (Draw draw : plan) remaining -= draw.amount;
        if (exact && remaining > 0) return 0;
        if (!remove) return amount - remaining;

        int moved = 0;
        if (!exact) {
            for (Draw draw : plan) {
                if (draw.pay(state)) moved += (int) draw.network.extract(draw.amount, Actionable.MODULATE);
            }
            return moved;
        }

        // Run all third-party power handlers before touching any mana.
        for (Draw draw : plan) if (!draw.pay(state)) return 0;
        boolean success = false;
        try {
            for (Draw draw : plan) {
                if (draw.network.extract(draw.amount, Actionable.MODULATE) != draw.amount) return 0;
            }
            success = true;
            return amount;
        } finally {
            for (Draw draw : plan) draw.finish(success);
        }
    }
}
