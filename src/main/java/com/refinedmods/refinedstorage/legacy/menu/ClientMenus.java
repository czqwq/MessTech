package com.refinedmods.refinedstorage.legacy.menu;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.INetHandler;
import net.minecraft.world.World;

import com.refinedmods.refinedstorage.legacy.automation.RegulatorContainer;
import com.refinedmods.refinedstorage.legacy.automation.RegulatorScreen;
import com.refinedmods.refinedstorage.legacy.device.DeviceContainer;
import com.refinedmods.refinedstorage.legacy.device.DeviceScreen;
import com.refinedmods.refinedstorage.legacy.grid.GridContainer;
import com.refinedmods.refinedstorage.legacy.grid.GridScreen;
import com.refinedmods.refinedstorage.legacy.monitor.MonitorContainer;
import com.refinedmods.refinedstorage.legacy.monitor.MonitorScreen;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Keep Minecraft, GuiContainer and optional client integrations off the dedicated server's class path. */
@SideOnly(Side.CLIENT)
final class ClientMenus {

    private ClientMenus() {}

    static Object open(int session, EntityPlayer player, World world, int x, int y, int z) {
        if (session == RSAccess.GUI_CARD) return RSAccess.openCardScreen(player, x);
        RSContainer container = RSMenu.create(session, player, world, x, y, z);
        if (container instanceof GridContainer grid) return GridScreen.create(grid);
        if (container instanceof MonitorContainer monitor) return new MonitorScreen(monitor);
        if (container instanceof DeviceContainer device) return new DeviceScreen(device);
        if (container instanceof RegulatorContainer regulator) return new RegulatorScreen(regulator);
        return null;
    }

    static void update(INetHandler connection, MenuPackets.Update message) {
        Minecraft client = Minecraft.getMinecraft();
        client.func_152344_a(() -> {
            EntityPlayer player = client.thePlayer;
            if (player != null && client.getNetHandler() == connection
                && player.openContainer instanceof RSContainer menu) {
                menu.accept(message, player);
            }
        });
    }
}
