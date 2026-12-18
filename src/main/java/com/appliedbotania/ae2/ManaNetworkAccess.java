package com.appliedbotania.ae2;

import appeng.api.config.Actionable;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;

/** Amounts returned here are the quantities actually accepted or supplied by the ME network. */
public final class ManaNetworkAccess implements ManaPoolStorage {

    private final IMEMonitor<ManaStack> monitor;
    private final BaseActionSource source;

    @SuppressWarnings("unchecked")
    public ManaNetworkAccess(IStorageGrid storage, BaseActionSource source) {
        this.monitor = (IMEMonitor<ManaStack>) storage.getMEMonitor(ManaStorageChannel.INSTANCE);
        this.source = source;
    }

    public static ManaNetworkAccess of(IActionHost host) {
        IGridNode node = host == null ? null : host.getActionableNode();
        if (node == null || !node.isActive() || node.getGrid() == null) return null;
        IStorageGrid storage = node.getGrid()
            .getCache(IStorageGrid.class);
        return new ManaNetworkAccess(storage, new MachineSource(host));
    }

    public IMEMonitor<ManaStack> monitor() {
        return monitor;
    }

    @Override
    public long insert(long amount, Actionable mode) {
        if (monitor == null || amount <= 0) return 0;
        ManaStack left = monitor.injectItems(new ManaStack(amount), mode, source);
        return left == null ? amount : amount - left.getStackSize();
    }

    @Override
    public long extract(long amount, Actionable mode) {
        if (monitor == null || amount <= 0) return 0;
        ManaStack out = monitor.extractItems(new ManaStack(amount), mode, source);
        return out == null ? 0 : out.getStackSize();
    }

    public static long sum(long first, long second) {
        return first > Long.MAX_VALUE - second ? Long.MAX_VALUE : first + second;
    }

    // Leave headroom for Botania's max - current arithmetic on pools larger than an int.
    public static int visible(long stored, long space) {
        int reserve = (int) Math.min(Integer.MAX_VALUE / 2, space);
        return (int) Math.min(stored, Integer.MAX_VALUE - reserve);
    }
}
