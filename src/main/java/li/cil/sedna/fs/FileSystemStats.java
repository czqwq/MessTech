/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.fs;

public class FileSystemStats {

    public int blockSize = 512;
    public long blockCount;
    public long freeBlockCount;
    public long availableBlockCount;
    public long fileCount;
    public long freeFileCount;
    public static final int MAX_NAME_BYTES = 255;
    public int maxNameLength = MAX_NAME_BYTES;
}
