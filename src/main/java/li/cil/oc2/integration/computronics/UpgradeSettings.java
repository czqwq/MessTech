/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.computronics;

import net.minecraft.nbt.NBTTagCompound;

import li.cil.oc.api.network.Component;

/** Settings missing from the 1.9.13 upgrade drivers' NBT. Keep these with the item and use native setters on load. */
final class UpgradeSettings {

    private static final String CHAT_NAME = "oc2:chatName";
    private static final String CHAT_DISTANCE = "oc2:chatDistance";
    private final boolean speech;
    private String name;
    private int distance = -1;
    private int volume = -1;

    static UpgradeSettings forComponent(String type) {
        return switch (type) {
            case "chat" -> new UpgradeSettings(false);
            case "speech" -> new UpgradeSettings(true);
            default -> null;
        };
    }

    private UpgradeSettings(boolean speech) {
        this.speech = speech;
    }

    boolean update(String method, Object[] args, Object result) {
        if (speech) {
            if (!"setVolume".equals(method) || args == null || args.length == 0 || !(args[0] instanceof Number n)) {
                return false;
            }
            // RobotUpgradeSpeech.setVolume uses a float, then scales and rounds down to a byte.
            volume = (int) Math.floor(Math.max(0, Math.min(1, n.floatValue())) * 127F);
            return true;
        }
        // Use the returned value: the driver clamps distance to the server's own configured range.
        if (!(result instanceof Object[]values) || values.length == 0) return false;
        if ("setDistance".equals(method) && values[0] instanceof Number n) {
            distance = n.intValue();
        } else if ("setName".equals(method) && values[0] instanceof String value) {
            name = value;
        } else return false;
        return true;
    }

    void restore(Component component, NBTTagCompound data) throws Exception {
        if (speech) {
            if (data.hasKey("vo", 1)) {
                volume = Math.max(0, data.getByte("vo"));
                component.invoke("setVolume", null, volume / 127D);
            }
            return;
        }
        if (data.hasKey(CHAT_NAME, 8)) {
            String saved = data.getString(CHAT_NAME);
            if (ComputronicsCalls.fitsChat(saved, ComputronicsCalls.MAX_NAME_BYTES)) {
                update("setName", null, component.invoke("setName", null, saved));
            }
        }
        if (data.hasKey(CHAT_DISTANCE, 3)) {
            update("setDistance", null, component.invoke("setDistance", null, data.getInteger(CHAT_DISTANCE)));
        }
    }

    void write(NBTTagCompound data) {
        // 1.9.13 reads "vo" inside save() and otherwise resets the live speech volume to 127.
        if (volume >= 0) data.setByte("vo", (byte) volume);
        if (name != null) data.setString(CHAT_NAME, name);
        if (distance >= 0) data.setInteger(CHAT_DISTANCE, distance);
    }
}
