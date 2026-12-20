/* SPDX-License-Identifier: MIT */

package li.cil.oc2.projector;

import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** Independent, lossless RGB565 strips. A lost update can be repaired without replaying older frames. */
public final class PixelBands {

    private PixelBands() {}

    static byte[][] encode(byte[][] bands) {
        Deflater encoder = new Deflater(Deflater.BEST_SPEED);
        try {
            byte[] scratch = new byte[Framebuffer.BAND_SIZE];
            for (int i = 0; i < bands.length; i++) {
                if (bands[i] == null) continue;
                encoder.reset();
                encoder.setInput(bands[i]);
                encoder.finish();
                int count = encoder.deflate(scratch);
                // Keep incompressible data verbatim. Length alone distinguishes it from shorter zlib streams.
                if (encoder.finished() && count < scratch.length) {
                    bands[i] = Arrays.copyOf(scratch, count);
                }
            }
            return bands;
        } finally {
            encoder.end();
        }
    }

    /** Reject short, overlong, truncated and trailing data before replacing any pixels on screen. */
    public static byte[] decode(byte[] payload) {
        if (payload == null || payload.length == 0 || payload.length > Framebuffer.BAND_SIZE) return null;
        if (payload.length == Framebuffer.BAND_SIZE) return payload;
        Inflater decoder = new Inflater();
        try {
            byte[] result = new byte[Framebuffer.BAND_SIZE];
            decoder.setInput(payload);
            if (decoder.inflate(result) != result.length || !decoder.finished() || decoder.getRemaining() != 0) {
                return null;
            }
            return result;
        } catch (DataFormatException ignored) {
            return null;
        } finally {
            decoder.end();
        }
    }
}
