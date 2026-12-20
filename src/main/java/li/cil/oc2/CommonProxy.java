/* SPDX-License-Identifier: MIT */

package li.cil.oc2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

import cpw.mods.fml.common.network.IGuiHandler;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.ethernet.NetworkContainer;
import li.cil.oc2.ethernet.NetworkDevices;
import li.cil.oc2.gui.MachineContainer;
import li.cil.oc2.inet.GatewayContainer;
import li.cil.oc2.inet.InternetGateway;
import li.cil.oc2.serial.SerialContainer;
import li.cil.oc2.serial.SerialDevices;

public class CommonProxy implements IGuiHandler {

    public void init() {}

    public void manual(String entry) {}

    public void tickComputer(DeviceTile tile) {}

    public int renderId() {
        return 0;
    }

    @Override
    public Object getServerGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        if (world == null || player.worldObj != world) return null;
        return switch (id) {
            case 0, 1, 2, 3, 4, 5, 6 -> MachineContainer.open(id, player, world, x, y, z);
            case NetworkDevices.GUI_ID -> validSlot(player, x) ? new NetworkContainer(player, x) : null;
            case SerialDevices.GUI_ID -> validSlot(player, x) ? new SerialContainer(player, x) : null;
            case InternetGateway.GUI_ID -> GatewayContainer.open(player, world, x, y, z);
            default -> null;
        };
    }

    protected static boolean validSlot(EntityPlayer player, int slot) {
        return slot >= 0 && slot < 9 && player.inventory.currentItem == slot;
    }

    @Override
    public Object getClientGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        return null;
    }
}
