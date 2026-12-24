/* SPDX-License-Identifier: MIT */

package li.cil.oc2;

import java.util.List;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.terminal.Terminal;
import li.cil.oc2.vm.VirtualMachine;

/** World-facing interfaces are confined to the server thread. Worker threads only see the mounted guest devices. */
public interface MachineHost {

    MachineState state();

    World world();

    int x();

    int y();

    int z();

    ForgeDirection facing();

    boolean robot();

    boolean canUse(EntityPlayer player);

    void changed();

    /** Optional native devices share the same inventory lifecycle on a case and a robot. */
    default void saveOCDevices() {}

    default void syncOCDevices() {}

    default void addOCDevices(List<RpcDevice> out) {}

    default void saveInstalledDevices() {
        saveOCDevices();
        state().exportCards();
    }

    /** A visible native OC database, or null when the upgrade or the integration is unavailable. */
    default Object visibleDatabase(String address) {
        return null;
    }

    default void onOCShutdown() {}

    default UUID machineId() {
        return state().machineId();
    }

    default UUID owner() {
        return state().owner();
    }

    default IInventory hardware() {
        return state().hardware();
    }

    default IInventory robotCargo() {
        return null;
    }

    default int energy() {
        return state().energy();
    }

    default int energyCapacity() {
        return state().energyCapacity();
    }

    default int energyPerTick() {
        return state().energyPerTick();
    }

    default int receiveEnergy(int amount, boolean simulate) {
        return state().receiveEnergy(amount, simulate);
    }

    default boolean consumeEnergy(int amount, boolean simulate) {
        return state().consumeEnergy(amount, simulate);
    }

    default void output(byte[] bytes) {
        state().output(bytes);
    }

    default VirtualMachine machine() {
        return state().machine();
    }

    default Terminal terminal() {
        return state().terminal();
    }

    default List<DeviceTile> peripherals() {
        return state().peripherals();
    }

    default List<RpcDevice> rpcDevices() {
        return state().rpcDevices();
    }

    default String busError() {
        return state().busError();
    }

    default double busEnergyPerTick() {
        return state().busEnergyPerTick();
    }
}
