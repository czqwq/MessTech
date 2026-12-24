/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.drivers;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.nbt.NBTTagCompound;

import li.cil.oc.api.network.Component;
import li.cil.oc.api.network.ManagedEnvironment;
import li.cil.oc.api.network.Node;
import li.cil.oc.api.network.Visibility;
import li.cil.oc.server.driver.CompoundBlockEnvironment;
import li.cil.oc2.bus.DeviceBus;
import scala.Tuple2;

/** Owns exactly one environment created by a native block driver, never a node supplied by a tile. */
final class DriverAttachment {

    final DriverTarget target;
    final Component component;
    final List<Node> children;
    private final String block;
    private final ManagedEnvironment environment;
    private final boolean updates;
    private final Visibility maximumVisibility;
    private boolean closed;

    static DriverAttachment attach(DriverTarget target, String block, Node computer, ManagedEnvironment environment,
        NBTTagCompound saved) {
        if (computer.network() == null || environment == null
            || !(environment.node() instanceof Component component)
            || component == computer
            || component.network() != null) return null;
        DriverAttachment result = new DriverAttachment(target, block, environment, component);
        for (Node child : result.children) {
            if (child == component || child == computer || child.network() != null) return null;
        }
        try {
            // Loading OC's compound also restores the children's visibility, overriding its constructor's limits.
            if (matches(target, block, environment, saved)) {
                environment.load(
                    (NBTTagCompound) saved.getCompoundTag("data")
                        .copy());
            }
            result.limitVisibility();
            computer.connect(component);
            // OC's Node.connect() can return without connecting if the computer has just lost its network.
            if (!result.connected(computer)) {
                result.close();
                return null;
            }
            // Add-ons may change visibility in their onConnect callback, even on passive environments.
            result.limitVisibility();
            return result;
        } catch (Exception | LinkageError failure) {
            result.close();
            throw failure;
        }
    }

    private DriverAttachment(DriverTarget target, String block, ManagedEnvironment environment, Component component) {
        this.target = target;
        this.block = block;
        this.environment = environment;
        this.component = component;
        updates = environment.canUpdate();
        maximumVisibility = component.visibility() == Visibility.None ? Visibility.None : Visibility.Neighbors;
        // Only the nodes actually created by OC's driver belong to this attachment. A neighboring node
        // discovered after onConnect may belong to a different host.
        if (environment instanceof CompoundBlockEnvironment compound) {
            List<Node> owned = new ArrayList<>();
            scala.collection.Iterator<Tuple2<String, ManagedEnvironment>> entries = compound.environments()
                .iterator();
            while (entries.hasNext()) {
                Node child = entries.next()
                    ._2()
                    .node();
                if (child != null) owned.add(child);
            }
            children = List.copyOf(owned);
        } else children = List.of();
    }

    private static boolean matches(DriverTarget target, String block, ManagedEnvironment environment,
        NBTTagCompound saved) {
        return saved != null && saved.hasKey("id", 8)
            && saved.hasKey("block", 8)
            && saved.hasKey("type", 8)
            && saved.hasKey("x", 3)
            && saved.hasKey("y", 3)
            && saved.hasKey("z", 3)
            && saved.hasKey("side", 3)
            && target.id()
                .toString()
                .equals(saved.getString("id"))
            && target.x() == saved.getInteger("x")
            && target.y() == saved.getInteger("y")
            && target.z() == saved.getInteger("z")
            && target.side()
                .ordinal() == saved.getInteger("side")
            && (block.equals(saved.getString("block")) || DeviceBus.furnaceVariant(saved.getString("block"), block))
            && environment.getClass()
                .getName()
                .equals(saved.getString("type"))
            && saved.hasKey("data", 10);
    }

    NBTTagCompound save() {
        NBTTagCompound data = new NBTTagCompound();
        environment.save(data);
        NBTTagCompound saved = new NBTTagCompound();
        saved.setString(
            "id",
            target.id()
                .toString());
        saved.setInteger("x", target.x());
        saved.setInteger("y", target.y());
        saved.setInteger("z", target.z());
        saved.setInteger(
            "side",
            target.side()
                .ordinal());
        saved.setString("block", block);
        saved.setString(
            "type",
            environment.getClass()
                .getName());
        saved.setTag("data", data);
        return saved;
    }

    private void limitVisibility() {
        // Only this computer can perform the OC2 bus permission checks. Do not expose a new public OC adapter to
        // unrelated machines on its wired network, and do not increase the visibility of hidden components.
        if (component.visibility()
            .ordinal() > maximumVisibility.ordinal()) component.setVisibility(maximumVisibility);
        for (Node node : children) {
            if (node instanceof Component child && child.visibility() == Visibility.Network) {
                child.setVisibility(Visibility.Neighbors);
            }
        }
    }

    boolean connected(Node computer) {
        if (closed || component.network() == null
            || component.network() != computer.network()
            || !component.isNeighborOf(computer)) return false;
        for (Node child : children) {
            if (child.network() != component.network() || !child.isNeighborOf(component)) return false;
        }
        return true;
    }

    void tick() {
        if (closed) return;
        try {
            if (updates) environment.update();
        } finally {
            limitVisibility();
        }
    }

    void close() {
        if (closed) return;
        closed = true;
        try {
            // Do not leave a callable stale component if an add-on fails during its disconnect callbacks.
            component.setVisibility(Visibility.None);
        } finally {
            // Removing the compound node also runs OC's disconnect callbacks for the individual drivers.
            component.remove();
        }
    }
}
