/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import java.util.List;

import net.minecraft.nbt.NBTTagCompound;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Optional;
import li.cil.oc.api.network.Environment;
import li.cil.oc.api.network.Message;
import li.cil.oc.api.network.Node;
import li.cil.oc2.MachineHost;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.rpc.RpcDevice;

/**
 * OC cables discover environments on the tile itself. Forge removes the interface and all methods with native OC
 * signatures when OC is absent. The delegate and saved data left on this tile are independent of the OC class path.
 */
@Optional.Interface(modid = OCEnvironment.MOD_ID, iface = "li.cil.oc.api.network.Environment")
public abstract class OCEnvironment extends DeviceTile implements Environment {

    static final String MOD_ID = "OpenComputers";
    static final String TAG = "oc2:opencomputers";

    private Connection connection;
    private NBTTagCompound saved;

    @Override
    public void updateEntity() {
        super.updateEntity();
        if (worldObj == null || worldObj.isRemote || isInvalid()) return;
        if (connection == null && Loader.isModLoaded(MOD_ID)) {
            connection = connect();
            if (connection != null) {
                if (saved != null) {
                    connection.restore(saved);
                    saved = null;
                }
                // An optional API can become ready after the first bus scan.
                ((MachineHost) this).state()
                    .refreshDevices();
            }
        }
        if (connection != null) connection.tick();
    }

    /** Called after the first server tick has initialized the optional component network. */
    public final void addOCDevices(List<RpcDevice> out) {
        if (connection != null) out.add(connection.device());
    }

    public final void saveOCDevices() {
        if (connection != null) connection.saveCards();
    }

    public final void syncOCDevices() {
        if (connection != null) connection.sync();
    }

    /** A local transposer uses the native OC database directly, without copying item NBT into the guest. */
    public final Object visibleDatabase(String address) {
        return connection == null ? null : connection.visibleDatabase(address);
    }

    /** Called for outgoing NIC frames only. Received frames enter the NIC's input queue separately. */
    public final boolean onOCFrame(byte[] frame) {
        return connection != null && connection.sendFrame(frame);
    }

    /** A reboot may power off and start again between two tile ticks. Release the old guest immediately. */
    public final void onOCShutdown() {
        if (connection != null) connection.shutdown();
        else if (saved != null) clearGuestState(saved);
    }

    static void clearGuestState(NBTTagCompound tag) {
        tag.removeTag("ports");
        tag.removeTag("running");
        tag.removeTag("signals");
        tag.removeTag("known");
        tag.removeTag("pause");
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        disconnect();
        saved = tag.hasKey(TAG, 10) ? (NBTTagCompound) tag.getCompoundTag(TAG)
            .copy() : null;
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        if (connection != null) tag.setTag(TAG, connection.save());
        else if (saved != null) tag.setTag(TAG, saved.copy());
    }

    @Override
    public void invalidate() {
        disconnect();
        super.invalidate();
    }

    @Override
    public void onChunkUnload() {
        disconnect();
        super.onChunkUnload();
    }

    private void disconnect() {
        if (connection == null) return;
        saved = connection.save();
        connection.remove();
        connection = null;
    }

    @Optional.Method(modid = MOD_ID)
    private Connection connect() {
        return NativeBridge.create(this);
    }

    @Override
    @Optional.Method(modid = MOD_ID)
    public final Node node() {
        return connection != null ? ((NativeBridge) connection).node() : null;
    }

    // OC dispatches to the node's host (NativeBridge). Forward calls made directly on this tile as well.
    @Override
    @Optional.Method(modid = MOD_ID)
    public final void onConnect(Node node) {
        if (connection != null) ((NativeBridge) connection).onConnect(node);
    }

    @Override
    @Optional.Method(modid = MOD_ID)
    public final void onDisconnect(Node node) {
        if (connection != null) ((NativeBridge) connection).onDisconnect(node);
    }

    @Override
    @Optional.Method(modid = MOD_ID)
    public final void onMessage(Message message) {
        if (connection != null) ((NativeBridge) connection).onMessage(message);
    }

    interface Connection {

        void tick();

        void saveCards();

        void sync();

        RpcDevice device();

        Object visibleDatabase(String address);

        boolean sendFrame(byte[] frame);

        void shutdown();

        NBTTagCompound save();

        void restore(NBTTagCompound tag);

        void remove();
    }
}
