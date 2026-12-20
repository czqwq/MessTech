/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.computronics;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Adapts the native OC arguments before the driver's callback runs, including batched invocations. */
public final class ComputronicsCalls {

    // TileTapeDrive.read allocates the requested buffer before OC can check the result size.
    static final int MAX_TAPE_READ = 128 * 1024;

    private ComputronicsCalls() {}

    public static void prepare(String componentName, String method, Object[] args) {
        if (args == null || args.length == 0) return;
        if ("tape_drive".equals(componentName)) {
            if ("read".equals(method) && args[0] instanceof Number count) {
                double size = count.doubleValue();
                if (!Double.isFinite(size) || size > MAX_TAPE_READ) {
                    throw new IllegalArgumentException("Tape read exceeds 128 KiB");
                }
            } else if ("write".equals(method) && args[0] instanceof String text) {
                // Binary RPC arguments are already byte arrays. Plain UTF-8 strings may also contain NULs.
                args[0] = text.getBytes(StandardCharsets.UTF_8);
            }
        } else if ("radar".equals(componentName) && isScan(method) && args[0] instanceof Number distance) {
            // Radar charges for the requested radius before clamping the search box.
            if (!Double.isFinite(distance.doubleValue()) || distance.doubleValue() < 1) {
                throw new IllegalArgumentException("Radar distance must be positive");
            }
        } else if ("beep".equals(componentName) && "beep".equals(method) && args[0] instanceof Map<?, ?>notes) {
            // JSON object keys are strings. OC's generic conversion restores integer keys, but fractional
            // frequencies such as 261.63 Hz also need to arrive as numbers at DriverCardBeep.
            Map<Number, Object> pairs = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : notes.entrySet()) {
                Number key = frequency(entry.getKey());
                if (pairs.containsKey(key)) throw new IllegalArgumentException("Duplicate beep frequency");
                pairs.put(key, entry.getValue());
            }
            args[0] = pairs;
        }
    }

    private static boolean isScan(String method) {
        return "getEntities".equals(method) || "getItems".equals(method)
            || "getPlayers".equals(method)
            || "getMobs".equals(method);
    }

    private static double frequency(Object key) {
        double result;
        if (key instanceof Number n) result = n.doubleValue();
        else if (key instanceof String s && s.length() <= 32) {
            try {
                result = Double.parseDouble(s);
            } catch (NumberFormatException ignored) {
                throw new IllegalArgumentException("Invalid beep frequency");
            }
        } else throw new IllegalArgumentException("Invalid beep frequency");
        if (!Double.isFinite(result)) throw new IllegalArgumentException("Invalid beep frequency");
        return result;
    }
}
