package com.refinedmods.refinedstorage.legacy.wireless;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.StatCollector;

import org.lwjgl.input.Keyboard;

import com.refinedmods.refinedstorage.legacy.wireless.RSShortcuts.Terminal;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Client keyboard portion of upstream KeyMappings. Common packet classes stay loadable on dedicated servers. */
@SideOnly(Side.CLIENT)
public final class RSWirelessKeys {

    private static final Map<Terminal, KeyBinding> OPEN = new EnumMap<>(Terminal.class);
    private static final KeyBinding FOCUS = key("focus");
    private static final KeyBinding TO_NETWORK = key("to_network");
    private static final KeyBinding TO_INVENTORY = key("to_inventory");

    private RSWirelessKeys() {}

    public static void initialize() {
        for (Terminal type : Terminal.values()) {
            KeyBinding key = key("open_" + type.id);
            OPEN.put(type, key);
            ClientRegistry.registerKeyBinding(key);
        }
        ClientRegistry.registerKeyBinding(FOCUS);
        ClientRegistry.registerKeyBinding(TO_NETWORK);
        ClientRegistry.registerKeyBinding(TO_INVENTORY);
        FMLCommonHandler.instance()
            .bus()
            .register(new RSWirelessKeys());
    }

    private static KeyBinding key(String name) {
        return new KeyBinding("refinedstorage.wireless.key." + name, Keyboard.KEY_NONE, "itemGroup.refinedstorage");
    }

    public static void addShortcut(String id, List<String> lines) {
        for (var entry : OPEN.entrySet()) {
            if (!entry.getKey()
                .matches(id)) continue;
            int code = entry.getValue()
                .getKeyCode();
            if (code != Keyboard.KEY_NONE) {
                lines.add(
                    StatCollector.translateToLocalFormatted(
                        "refinedstorage.wireless.shortcut",
                        GameSettings.getKeyDisplayString(code)));
            }
            return;
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent tick) {
        if (tick.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        boolean canOpen = mc.thePlayer != null && mc.currentScreen == null && mc.inGameHasFocus;
        for (var entry : OPEN.entrySet()) {
            while (entry.getValue()
                .isPressed()) {
                if (!canOpen) continue;
                RSShortcuts.send(entry.getKey());
                canOpen = false;
            }
        }
    }

    // 1.7.10 has one global key map. Handle the GUI defaults locally so Tab still shows the player list in-game.
    public static boolean focus(int key) {
        return FOCUS.getKeyCode() == Keyboard.KEY_NONE ? key == Keyboard.KEY_TAB : key == FOCUS.getKeyCode();
    }

    public static boolean clearToNetwork(int key) {
        return TO_NETWORK.getKeyCode() == Keyboard.KEY_NONE ? key == Keyboard.KEY_X && GuiScreen.isCtrlKeyDown()
            : key == TO_NETWORK.getKeyCode();
    }

    public static boolean clearToInventory(int key) {
        return TO_INVENTORY.getKeyCode() != Keyboard.KEY_NONE && key == TO_INVENTORY.getKeyCode();
    }
}
