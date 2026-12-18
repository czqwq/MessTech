package com.appliedbotania.pool;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import com.appliedbotania.BotaniaApplie;
import com.appliedbotania.ae2.ManaNetworkAccess;
import com.appliedbotania.ae2.ManaStack;

import appeng.api.config.Actionable;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.storage.IBaseMonitor;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.IMEMonitorHandlerReceiver;
import appeng.api.util.AECableType;
import appeng.api.util.DimensionalCoord;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import vazkii.botania.api.internal.IManaBurst;
import vazkii.botania.api.mana.IManaCollector;
import vazkii.botania.api.mana.ManaNetworkEvent;
import vazkii.botania.common.block.ModBlocks;
import vazkii.botania.common.block.tile.mana.TilePool;
import vazkii.botania.common.core.handler.ManaNetworkHandler;

public final class TileFluixManaPool extends TilePool implements IManaCollector, IGridProxyable, IActionHost {

    private final AENetworkProxy proxy = new AENetworkProxy(this, "proxy", new ItemStack(BotaniaApplie.pool), true);
    private int localMana;
    private long displayed, capacity = Integer.MAX_VALUE;
    private boolean online;
    private int ticks;
    private IMEMonitor<ManaStack> observed;
    private long networkMana, networkSpace;
    private boolean stale = true;
    private final IMEMonitorHandlerReceiver<ManaStack> listener = new IMEMonitorHandlerReceiver<ManaStack>() {

        public boolean isValid(Object token) {
            return token == observed && !isInvalid();
        }

        public void postChange(IBaseMonitor<ManaStack> monitor, Iterable<ManaStack> changes, BaseActionSource source) {
            stale = true;
        }

        public void onListUpdate() {
            stale = true;
        }
    };

    private void observe(IMEMonitor<ManaStack> monitor) {
        if (monitor == observed) return;
        if (observed != null) observed.removeListener(listener);
        observed = monitor;
        if (monitor != null) monitor.addListener(listener, monitor);
        networkMana = networkSpace = 0;
        stale = true;
    }

    // Monitor callbacks cover inventory changes, but AE can also lock the monitor without notifying us.
    // Only the HUD and comparator may use this cache.
    private void refreshDisplay(ManaNetworkAccess net) {
        observe(net == null ? null : net.monitor());
        if (observed == null || !stale) return;
        stale = false;
        networkMana = net.extract(Long.MAX_VALUE, Actionable.SIMULATE);
        networkSpace = net.insert(Long.MAX_VALUE, Actionable.SIMULATE);
    }

    public TileFluixManaPool() {
        manaCap = Integer.MAX_VALUE;
        proxy.setFlags(GridFlags.REQUIRE_CHANNEL);
    }

    public AENetworkProxy getProxy() {
        return proxy;
    }

    public DimensionalCoord getLocation() {
        return new DimensionalCoord(this);
    }

    public IGridNode getGridNode(ForgeDirection side) {
        return proxy.getNode();
    }

    public AECableType getCableConnectionType(ForgeDirection side) {
        return AECableType.SMART;
    }

    public IGridNode getActionableNode() {
        return proxy.getNode();
    }

    public void securityBreak() {
        worldObj.func_147480_a(xCoord, yCoord, zCoord, true);
    }

    public void gridChanged() {
        observe(null);
        ticks = 0;
    }

    public void onClientDisplayTick() {}

    public float getManaYieldMultiplier(IManaBurst burst) {
        return 1F;
    }

    public int getMaxMana() {
        // The local buffer alone already fills Botania's entire int range.
        return manaCap;
    }

    public long displayed() {
        return displayed;
    }

    public long capacity() {
        return capacity;
    }

    public boolean online() {
        return online;
    }

    public double fraction() {
        return (double) displayed / capacity;
    }

    @Override
    public int getCurrentMana() {
        if (worldObj == null || worldObj.isRemote) return ManaNetworkAccess.visible(displayed, capacity - displayed);
        ManaNetworkAccess net = ManaNetworkAccess.of(this);
        // Botania can credit a flower or tablet before calling recieveMana. A locked grid supplies zero.
        return net == null ? localMana : net.poolBalance(localMana);
    }

    @Override
    public int getAvailableSpaceForMana() {
        if (worldObj == null || worldObj.isRemote) return (int) Math.min(Integer.MAX_VALUE, capacity - displayed);
        ManaNetworkAccess net = ManaNetworkAccess.of(this);
        return net == null ? manaCap - localMana : net.poolSpace(localMana);
    }

    @Override
    public boolean isFull() {
        return getAvailableSpaceForMana() == 0 && worldObj.getBlock(xCoord, yCoord - 1, zCoord) != ModBlocks.manaVoid;
    }

    @Override
    public void recieveMana(int amount) {
        if (worldObj == null || worldObj.isRemote || amount == 0) return;
        ManaNetworkAccess net = ManaNetworkAccess.of(this);
        if (amount > 0) {
            long left = net == null ? amount : amount - net.insert(amount, Actionable.MODULATE);
            localMana = (int) Math.min(manaCap, localMana + left);
        } else {
            long needed = -(long) amount;
            int taken = (int) Math.min(localMana, needed);
            localMana -= taken;
            long supplied = net == null ? 0 : net.extract(needed - taken, Actionable.MODULATE);
            if (taken == 0 && supplied == 0) return;
        }
        stale = true;
        markDirty();
        markDispatchable();
    }

    @Override
    public void updateEntity() {
        if (isInvalid()) return;
        if (!ManaNetworkHandler.instance.isCollectorIn(this)) ManaNetworkEvent.addCollector(this);
        if (!worldObj.isRemote) {
            if (!proxy.isReady()) proxy.onReady();
            if (++ticks % 40 == 0) stale = true;
            if (ticks % 10 == 1 || online != proxy.isActive()) {
                ManaNetworkAccess net = ManaNetworkAccess.of(this);
                if (net != null && localMana > 0) {
                    int moved = (int) net.insert(localMana, Actionable.MODULATE);
                    localMana -= moved;
                    if (moved > 0) {
                        stale = true;
                        markDirty();
                    }
                }
                refreshDisplay(net);
                long amount = ManaNetworkAccess.sum(localMana, networkMana);
                long total = ManaNetworkAccess.sum(amount, ManaNetworkAccess.sum(manaCap - localMana, networkSpace));
                if (amount != displayed || total != capacity || online != (net != null)) {
                    displayed = amount;
                    capacity = total;
                    online = net != null;
                    markDispatchable();
                    worldObj.func_147453_f(xCoord, yCoord, zCoord, getBlockType());
                }
            }
        }
        // Keep Botania's catalyst, bellows, charge direction, particle and item transfer logic.
        super.updateEntity();
    }

    @Override
    public void invalidate() {
        observe(null);
        proxy.invalidate();
        ManaNetworkEvent.removeCollector(this);
        super.invalidate();
    }

    @Override
    public void onChunkUnload() {
        observe(null);
        proxy.onChunkUnload();
        ManaNetworkEvent.removeCollector(this);
        super.onChunkUnload();
    }

    @Override
    public void writeCustomNBT(NBTTagCompound tag) {
        super.writeCustomNBT(tag);
        tag.setInteger("mana", localMana);
        tag.setLong("displayed", displayed);
        tag.setLong("capacity", capacity);
        tag.setBoolean("online", online);
    }

    public void onDataPacket(net.minecraft.network.NetworkManager net,
        net.minecraft.network.play.server.S35PacketUpdateTileEntity packet) {
        super.onDataPacket(net, packet);
        NBTTagCompound tag = packet.func_148857_g();
        displayed = tag.getLong("displayed");
        capacity = Math.max(Integer.MAX_VALUE, tag.getLong("capacity"));
        online = tag.getBoolean("online");
    }

    @Override
    public void readCustomNBT(NBTTagCompound tag) {
        super.readCustomNBT(tag);
        manaCap = Integer.MAX_VALUE;
        localMana = Math.max(0, tag.getInteger("mana"));
        displayed = tag.hasKey("displayed") ? tag.getLong("displayed") : localMana;
        capacity = Math.max(Integer.MAX_VALUE, tag.getLong("capacity"));
        online = tag.getBoolean("online");
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        proxy.writeToNBT(tag);
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        proxy.readFromNBT(tag);
    }

    @Override
    public net.minecraft.network.Packet getDescriptionPacket() {
        NBTTagCompound tag = new NBTTagCompound();
        writeCustomNBT(tag);
        tag.setLong("displayed", displayed);
        tag.setLong("capacity", capacity);
        tag.setBoolean("online", online);
        return new net.minecraft.network.play.server.S35PacketUpdateTileEntity(xCoord, yCoord, zCoord, -999, tag);
    }
}
