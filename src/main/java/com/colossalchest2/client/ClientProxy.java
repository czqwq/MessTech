package com.colossalchest2.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.common.MinecraftForge;

import org.lwjgl.input.Keyboard;

import com.colossalchest2.ChestContainer;
import com.colossalchest2.ChestGui;
import com.colossalchest2.ChestTile;
import com.colossalchest2.ColossalChests;
import com.colossalchest2.CommonProxy;
import com.colossalchest2.CoreTile;
import com.colossalchest2.DisplayInteraction;
import com.colossalchest2.MiniContainer;
import com.colossalchest2.MiniGui;
import com.colossalchest2.MiniTile;
import com.colossalchest2.ToolContainer;
import com.colossalchest2.ToolGui;
import com.colossalchest2.WallContainer;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.client.registry.RenderingRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;

public class ClientProxy extends CommonProxy {

    private int id;

    @Override
    public ChestContainer openChest() {
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        return player != null && player.openContainer instanceof ChestContainer chest ? chest : null;
    }

    @Override
    public void init() {
        MinecraftForge.EVENT_BUS.register(this);
        FMLCommonHandler.instance()
            .bus()
            .register(this);
        id = RenderingRegistry.getNextAvailableRenderId();
        ChestRenderer renderer = new ChestRenderer(id);
        RenderingRegistry.registerBlockHandler(renderer);
        ClientRegistry.bindTileEntitySpecialRenderer(CoreTile.class, renderer);
        ClientRegistry.bindTileEntitySpecialRenderer(MiniTile.class, renderer);
    }

    // A held attack otherwise sends multiple START_DESTROY packets, especially in creative.
    @SubscribeEvent
    public void displayClick(MouseEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!event.buttonstate || event.button < 0
            || event.button - 100 != mc.gameSettings.keyBindAttack.getKeyCode()
            || !targetDisplay(mc)) return;
        event.setCanceled(true);
        take(mc);
    }

    @SubscribeEvent
    public void keyboardAttack(InputEvent.KeyInputEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        int code = Keyboard.getEventKey();
        if (code <= 0 || code != mc.gameSettings.keyBindAttack.getKeyCode()
            || !Keyboard.getEventKeyState()
            || !targetDisplay(mc)) return;
        KeyBinding.setKeyBindState(code, false);
        if (mc.gameSettings.keyBindAttack.isPressed() && !Keyboard.isRepeatEvent()) take(mc);
    }

    private boolean targetDisplay(Minecraft mc) {
        if (mc.currentScreen != null || !mc.inGameHasFocus || mc.thePlayer == null || mc.theWorld == null) return false;
        MovingObjectPosition hit = mc.objectMouseOver;
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK
            || hit.sideHit < 0
            || hit.sideHit > 5
            || DisplayInteraction.mining(mc.thePlayer)
            || mc.theWorld.getBlock(hit.blockX, hit.blockY, hit.blockZ) != ColossalChests.Part.DISPLAY.block
            || !(mc.theWorld.getTileEntity(hit.blockX, hit.blockY, hit.blockZ) instanceof ChestTile tile)
            || !tile.enabled(hit.sideHit, 0)) return false;
        return true;
    }

    private void take(Minecraft mc) {
        MovingObjectPosition hit = mc.objectMouseOver;
        mc.thePlayer.swingItem();
        mc.thePlayer.sendQueue
            .addToSendQueue(new C07PacketPlayerDigging(0, hit.blockX, hit.blockY, hit.blockZ, hit.sideHit));
    }

    @Override
    public int renderId() {
        return id;
    }

    @Override
    public Object getClientGuiElement(int id, EntityPlayer p, World w, int x, int y, int z) {
        Object menu = getServerGuiElement(id, p, w, x, y, z);
        if (menu instanceof ToolContainer tool) return new ToolGui(tool);
        if (menu instanceof MiniContainer mini) return new MiniGui(mini);
        if (menu instanceof WallContainer wall) return new WallGui(wall);
        if (menu instanceof ChestContainer chest) return new ChestGui(chest);
        return null;
    }
}
