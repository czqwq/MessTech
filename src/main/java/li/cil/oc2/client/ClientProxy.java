/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

import li.cil.oc2.CommonProxy;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.client.gui.MachineGui;
import li.cil.oc2.client.inet.GuiGateway;
import li.cil.oc2.client.manual.GuiManual;
import li.cil.oc2.client.projector.ProjectorRenderer;
import li.cil.oc2.client.render.OC2Renderers;
import li.cil.oc2.client.serial.GuiSerialCard;
import li.cil.oc2.client.sound.SoundPlayer;
import li.cil.oc2.ethernet.NetworkDevices;
import li.cil.oc2.ethernet.client.GuiNetwork;
import li.cil.oc2.inet.InternetGateway;
import li.cil.oc2.serial.SerialDevices;

public final class ClientProxy extends CommonProxy {

    @Override
    public void init() {
        OC2Renderers.initialize();
        MachineGui.initialize();
        ProjectorRenderer.initialize();
        SoundPlayer.initialize();
    }

    @Override
    public void manual(String entry) {
        Minecraft.getMinecraft()
            .displayGuiScreen(new GuiManual(entry));
    }

    @Override
    public int renderId() {
        return OC2Renderers.renderId();
    }

    @Override
    public void tickComputer(DeviceTile tile) {
        SoundPlayer.tickComputer(tile);
    }

    @Override
    public Object getClientGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        Object gui = switch (id) {
            case 0, 1, 2, 3, 4, 5, 6 -> MachineGui.open(id, player, world, x, y, z);
            case NetworkDevices.GUI_ID -> x >= 0 && x < 9 ? new GuiNetwork(player, x) : null;
            case SerialDevices.GUI_ID -> x >= 0 && x < 9 ? new GuiSerialCard(player, x) : null;
            case InternetGateway.GUI_ID -> GuiGateway.open(player, world, x, y, z);
            default -> null;
        };
        // Even a late open packet gets a fresh window so FML cannot overwrite the player inventory's window ID.
        return gui != null ? gui : MachineGui.unavailable();
    }
}
