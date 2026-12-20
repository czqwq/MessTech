/*
 * SPDX-License-Identifier: MIT
 * Based on OpenComputers II CpmImage and CpmSystemDisk, copyright 2020-2026 Florian "Sangar" Nücke.
 */
package li.cil.oc2.media;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Locale;

/** Adds user-zero, single-extent files to the stock Sedna CP/M disk. Custom disk images are left intact. */
final class CpmImage {

    // sedna-cpm 0.4.0, generated/geometry.properties. The first two tracks hold the boot area.
    private static final int RECORD_SIZE = 128;
    private static final int TRACK_SIZE = 32 * RECORD_SIZE;
    static final int IMAGE_SIZE = 128 * TRACK_SIZE;
    static final int MAX_FILE_SIZE = 128 * RECORD_SIZE;
    private static final int BLOCK_SIZE = 2048;
    private static final int DIRECTORY = 2 * TRACK_SIZE;
    private static final int ENTRY_SIZE = 32;
    private static final int END_DIRECTORY = DIRECTORY + 128 * ENTRY_SIZE;
    private static final int BLOCKS = (IMAGE_SIZE - DIRECTORY) / BLOCK_SIZE;
    private static final int END_OF_FILE = 0x1A;

    private CpmImage() {}

    static void addFile(byte[] image, String file, byte[] input) throws IOException {
        if (image.length != IMAGE_SIZE) throw new IOException("Unexpected CP/M floppy geometry");
        byte[] name = entryName(file);
        byte[] data = toCpmText(input);
        if (data.length > MAX_FILE_SIZE) throw new IOException("CP/M file exceeds one 16 KiB extent");

        int free = -1;
        BitSet used = new BitSet(BLOCKS);
        used.set(0, (END_DIRECTORY - DIRECTORY) / BLOCK_SIZE);
        for (int entry = DIRECTORY; entry < END_DIRECTORY; entry += ENTRY_SIZE) {
            if ((image[entry] & 0xFF) == 0xE5) {
                if (free < 0) free = entry;
                continue;
            }
            if (matches(image, entry, name)) throw new IOException("Duplicate CP/M file " + file);
            for (int i = 16; i < ENTRY_SIZE; i++) {
                used.set(image[entry + i] & 0xFF);
            }
        }
        if (free < 0) throw new IOException("CP/M directory is full");

        // Resolve all addresses before modifying the image. An oversized add must not damage the next file.
        int[] blocks = new int[(data.length + BLOCK_SIZE - 1) / BLOCK_SIZE];
        int next = 0;
        for (int i = 0; i < blocks.length; i++) {
            next = used.nextClearBit(next);
            if (next >= BLOCKS) throw new IOException("CP/M disk is full");
            blocks[i] = next++;
        }

        Arrays.fill(image, free, free + ENTRY_SIZE, (byte) 0);
        System.arraycopy(name, 0, image, free + 1, name.length);
        int records = (data.length + RECORD_SIZE - 1) / RECORD_SIZE;
        image[free + 15] = (byte) records;
        for (int i = 0; i < blocks.length; i++) {
            image[free + 16 + i] = (byte) blocks[i];
            int offset = DIRECTORY + blocks[i] * BLOCK_SIZE;
            int count = Math.min(BLOCK_SIZE, data.length - i * BLOCK_SIZE);
            System.arraycopy(data, i * BLOCK_SIZE, image, offset, count);
            int padded = (count + RECORD_SIZE - 1) / RECORD_SIZE * RECORD_SIZE;
            Arrays.fill(image, offset + count, offset + padded, (byte) END_OF_FILE);
        }
    }

    private static boolean matches(byte[] image, int entry, byte[] name) {
        for (int i = 0; i < name.length; i++) {
            // CP/M stores attributes in the high bit.
            if ((image[entry + 1 + i] & 0x7F) != name[i]) return false;
        }
        return true;
    }

    private static byte[] entryName(String file) throws IOException {
        for (int i = 0; i < file.length(); i++) {
            if (file.charAt(i) < 0x20 || file.charAt(i) > 0x7E) throw new IOException("Non-ASCII CP/M name " + file);
        }
        int dot = file.indexOf('.');
        int length = dot < 0 ? file.length() : dot;
        if (length == 0 || length > 8 || dot != file.lastIndexOf('.') || (dot >= 0 && file.length() - dot > 4)) {
            throw new IOException("Invalid CP/M 8.3 name " + file);
        }
        String upper = file.toUpperCase(Locale.ROOT);
        byte[] result = new byte[11];
        Arrays.fill(result, (byte) ' ');
        for (int i = 0; i < length; i++) result[i] = (byte) upper.charAt(i);
        if (dot >= 0) {
            for (int i = dot + 1; i < upper.length(); i++) result[8 + i - dot - 1] = (byte) upper.charAt(i);
        }
        return result;
    }

    private static byte[] toCpmText(byte[] input) {
        for (byte value : input) {
            if (value != '\t' && value != '\r' && value != '\n' && (value < 0x20 || value > 0x7E)) return input;
        }
        ByteArrayOutputStream result = new ByteArrayOutputStream(input.length + 1);
        for (byte value : input) {
            if (value == '\r') continue;
            if (value == '\n') result.write('\r');
            result.write(value);
        }
        result.write(END_OF_FILE);
        return result.toByteArray();
    }
}
