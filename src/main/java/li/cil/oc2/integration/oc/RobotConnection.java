/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import java.util.List;

import net.minecraft.inventory.IInventory;
import net.minecraft.nbt.NBTTagCompound;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Optional;
import li.cil.oc2.Config;
import li.cil.oc2.MachineHost;
import li.cil.oc2.integration.computronics.ComputronicsCards;
import li.cil.oc2.rpc.RpcDevice;

/**
 * An OC2 robot is never an OC cable endpoint. Its own upgrades still need a native Context and an isolated
 * component network for calls and signals. Do not allocate a network or expose a modem for an empty robot.
 */
public final class RobotConnection {

    private final MachineHost host;
    private OCEnvironment.Connection connection;
    private NBTTagCompound saved;
    private boolean scan = true;

    public RobotConnection(MachineHost host) {
        this.host = host;
    }

    public void tick() {
        if (host.world() == null || host.world().isRemote) return;
        if (scan) {
            scan = false;
            if (!installed()) {
                if (connection != null) {
                    dispose();
                    host.state()
                        .refreshDevices();
                }
                saved = null;
                scan = false;
                return;
            }
            if (connection == null) {
                connection = connect();
                if (connection == null) {
                    // OC can finish initializing after the first inventory scan.
                    scan = true;
                    return;
                }
                if (saved != null) {
                    connection.restore(saved);
                    saved = null;
                }
                host.state()
                    .refreshDevices();
            }
        }
        if (connection != null) connection.tick();
    }

    private boolean installed() {
        if (!host.robot() || !Config.allowOCComponents || !Loader.isModLoaded(OCEnvironment.MOD_ID)) return false;
        IInventory slots = host.hardware();
        for (int i = 8; i < slots.getSizeInventory(); ++i) {
            if (ComputronicsCards.acceptsUpgrade(slots.getStackInSlot(i))
                || NativeUpgrades.accepts(slots.getStackInSlot(i))) return true;
        }
        return false;
    }

    @Optional.Method(modid = OCEnvironment.MOD_ID)
    private OCEnvironment.Connection connect() {
        return NativeBridge.createRobot(host);
    }

    public void addDevices(List<RpcDevice> out) {
        if (connection != null) out.add(connection.device());
    }

    public void sync() {
        scan = true;
        if (connection != null) connection.sync();
    }

    public void saveCards() {
        if (connection != null) connection.saveCards();
    }

    public Object visibleDatabase(String address) {
        return connection == null ? null : connection.visibleDatabase(address);
    }

    public void shutdown() {
        if (connection != null) connection.shutdown();
        else if (saved != null) OCEnvironment.clearGuestState(saved);
    }

    public void write(NBTTagCompound tag) {
        if (connection != null) tag.setTag(OCEnvironment.TAG, connection.save());
        else if (saved != null) tag.setTag(OCEnvironment.TAG, saved.copy());
        else tag.removeTag(OCEnvironment.TAG);
    }

    public void read(NBTTagCompound tag) {
        if (connection != null) {
            connection.remove();
            connection = null;
        }
        saved = tag.hasKey(OCEnvironment.TAG, 10) ? (NBTTagCompound) tag.getCompoundTag(OCEnvironment.TAG)
            .copy() : null;
        scan = true;
    }

    public void dispose() {
        scan = true;
        if (connection == null) return;
        saved = connection.save();
        connection.remove();
        connection = null;
    }
}
