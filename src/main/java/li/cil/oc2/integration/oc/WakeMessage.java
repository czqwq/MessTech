/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import java.nio.charset.StandardCharsets;

import net.minecraft.nbt.NBTTagCompound;

/** OC's WakeMessageAware protocol. The message belongs to the modem, not to an open port or the running OS. */
final class WakeMessage {

    private static final String MESSAGE = "wakeMessage";
    private static final String FUZZY = "wakeMessageFuzzy";
    private static final int LIMIT = 16384;

    private String message;
    private boolean fuzzy;

    Object[] get() {
        return new Object[] { message, fuzzy };
    }

    Object[] set(Object value, Boolean ignoreExtra) {
        String text = value == null ? null : text(value);
        if (value != null && (text == null || text.length() > LIMIT)) {
            throw new IllegalArgumentException("Invalid OC wake message");
        }
        Object[] previous = get();
        message = text;
        if (ignoreExtra != null) fuzzy = ignoreExtra;
        return previous;
    }

    private static String text(Object value) {
        if (value instanceof String text) return text;
        if (value instanceof byte[]bytes && bytes.length <= LIMIT) return new String(bytes, StandardCharsets.UTF_8);
        return null;
    }

    boolean matches(Object[] fields) {
        return message != null && fields.length > 0 && (fuzzy || fields.length == 1) && message.equals(text(fields[0]));
    }

    void save(NBTTagCompound tag) {
        if (message != null) tag.setString(MESSAGE, message);
        else tag.removeTag(MESSAGE);
        tag.setBoolean(FUZZY, fuzzy);
    }

    void restore(NBTTagCompound tag) {
        message = tag.hasKey(MESSAGE, 8) ? tag.getString(MESSAGE) : null;
        if (message != null && message.length() > LIMIT) message = null;
        fuzzy = tag.getBoolean(FUZZY);
    }
}
