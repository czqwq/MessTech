package com.refinedmods.refinedstorage.legacy.network;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Set;

import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.refinedmods.refinedstorage.legacy.RSNode;

/** Cached, server-only membership data. Position uses the actual World, not a possibly reused dimension ID. */
final class NetworkEntry {

    record Position(World world, int x, int y, int z) {

        Position(RSNode node) {
            this(node.getWorldObj(), node.xCoord, node.yCoord, node.zCoord);
        }

        Position offset(ForgeDirection direction) {
            return new Position(world, x + direction.offsetX, y + direction.offsetY, z + direction.offsetZ);
        }
    }

    static final Comparator<NetworkEntry> ORDER = ((Comparator<NetworkEntry>) NetworkEntry::compareWorld)
        .thenComparingInt(entry -> entry.position.y())
        .thenComparingInt(entry -> entry.position.z())
        .thenComparingInt(entry -> entry.position.x());

    private static int compareWorld(NetworkEntry a, NetworkEntry b) {
        World first = a.position.world();
        World second = b.position.world();
        return first == second ? 0 : Integer.compare(first.provider.dimensionId, second.provider.dimensionId);
    }

    final RSNode node;
    final Position position;
    final Set<NetworkEntry> senders;
    NetworkEntry receiver;
    long retryAfter;
    long receiverEpoch;
    boolean waitingForReceiver;
    int facing;
    int color;
    long revision;
    long usage;
    boolean enabled;
    boolean relayThrough;
    boolean mounted;
    boolean remount;
    boolean reassigned = true;

    NetworkEntry(RSNode node, Position position) {
        this.node = node;
        this.position = position;
        senders = node.is("network_receiver") ? new LinkedHashSet<>() : null;
        facing = node.facing;
        color = node.color;
        revision = node.revision;
    }

    void disconnect() {
        if (receiver != null) {
            receiver.senders.remove(this);
            receiver = null;
        }
        if (senders != null) {
            for (NetworkEntry sender : senders) sender.receiver = null;
            senders.clear();
        }
    }
}
