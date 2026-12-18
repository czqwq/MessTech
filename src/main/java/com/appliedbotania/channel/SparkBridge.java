package com.appliedbotania.channel;

import java.util.EnumSet;

import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import com.appliedbotania.BotaniaApplie;

import appeng.api.AEApi;
import appeng.api.exceptions.FailedConnection;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.util.AECableType;
import appeng.api.util.DimensionalCoord;
import appeng.me.GridNode;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.util.Platform;

/** One compressed input on the controller, with a pair of isolated dense outer nodes. */
public final class SparkBridge {

    final IGridNode controller, target;
    final ForgeDirection face;
    private final Port input, sender, receiver;
    private final IGridConnection[] links = new IGridConnection[4];

    SparkBridge(IGridNode controller, IGridNode target, ForgeDirection face) {
        this.controller = controller;
        this.target = target;
        this.face = face;
        input = new Port(controller, face, target);
        sender = new Port(controller, ForgeDirection.UNKNOWN, target);
        receiver = new Port(target, ForgeDirection.UNKNOWN, target);
    }

    boolean connect() {
        // Refuse incompatible endpoints before creating temporary nodes on either network.
        if (controller instanceof GridNode from && target instanceof GridNode to && Platform.securityCheck(from, to))
            return false;
        boolean ready = false;
        try {
            input.open();
            sender.open();
            receiver.open();
            var api = AEApi.instance();
            links[0] = api.createGridConnection(controller, input.proxy.getNode());
            links[1] = api.createGridConnection(input.proxy.getNode(), sender.proxy.getNode());
            links[2] = api.createGridConnection(receiver.proxy.getNode(), target);
            links[3] = api.createGridConnection(sender.proxy.getNode(), receiver.proxy.getNode());
            ready = live();
            return ready;
        } catch (FailedConnection rejected) {
            return false;
        } finally {
            if (!ready) close();
        }
    }

    boolean live() {
        if (input.broken || sender.broken
            || receiver.broken
            || controller.getGrid() == null
            || target.getGrid() != controller.getGrid()) return false;
        for (IGridConnection link : links) {
            // Pathing can exchange a and b when it sets the controller route.
            if (link == null || !link.a()
                .getConnections()
                .contains(link)
                || !link.b()
                    .getConnections()
                    .contains(link))
                return false;
        }
        return true;
    }

    int usedChannels() {
        return links[3].getUsedChannels();
    }

    void close() {
        receiver.proxy.invalidate();
        sender.proxy.invalidate();
        input.proxy.invalidate();
    }

    public static final class Port implements IGridProxyable {

        final IGridNode anchor;
        final IGridNode target;
        final AENetworkProxy proxy;
        public final ForgeDirection face;
        boolean broken;

        Port(IGridNode anchor, ForgeDirection face, IGridNode target) {
            this.anchor = anchor;
            this.face = face;
            this.target = target;
            boolean inner = face != ForgeDirection.UNKNOWN;
            ItemStack icon = new ItemStack(inner ? BotaniaApplie.mainSpark : BotaniaApplie.spark);
            proxy = new AENetworkProxy(this, "spark", icon, false);
            proxy.setValidSides(EnumSet.noneOf(ForgeDirection.class));
            if (inner)
                proxy.setFlags(GridFlags.DENSE_CAPACITY, GridFlags.REQUIRE_CHANNEL, GridFlags.COMPRESSED_CHANNEL);
            else proxy.setFlags(GridFlags.DENSE_CAPACITY, GridFlags.CANNOT_CARRY_COMPRESSED);
        }

        void open() {
            proxy.onReady();
            proxy.getNode()
                .setPlayerID(anchor.getPlayerID());
        }

        public int capacity(int nativeCapacity) {
            // Respect the endpoint's actual AE limit, including custom high-capacity cables.
            if (!(target instanceof GridNode node)) return nativeCapacity;
            int channels = node.getMaxChannels();
            if (face != ForgeDirection.UNKNOWN && channels < Integer.MAX_VALUE) channels++;
            return Math.max(nativeCapacity, channels);
        }

        public AENetworkProxy getProxy() {
            return proxy;
        }

        public DimensionalCoord getLocation() {
            return anchor.getGridBlock()
                .getLocation();
        }

        public void gridChanged() {}

        public IGridNode getGridNode(ForgeDirection side) {
            return proxy.getNode();
        }

        public AECableType getCableConnectionType(ForgeDirection side) {
            return AECableType.NONE;
        }

        public void securityBreak() {
            broken = true;
        }
    }
}
