package li.cil.oc2.net;

import li.cil.oc2.Config;

/** Per-connection item tooltip values. The client never replaces its local or integrated server configuration. */
public final class DisplayConfig {

    static final int COUNT = 9;
    private static volatile int[] remote;

    private DisplayConfig() {}

    public static int capacity(String id) {
        return switch (id) {
            case "memory_small" -> value(0);
            case "memory_medium" -> value(1);
            case "memory_large" -> value(2);
            case "hard_drive_small" -> value(3);
            case "hard_drive_medium" -> value(4);
            case "hard_drive_large" -> value(5);
            case "floppy" -> value(6);
            case "flash_memory" -> 8192;
            default -> 0;
        };
    }

    public static int frequency(String id) {
        return switch (id) {
            case "cpu_riscv" -> value(7);
            case "cpu_z80" -> value(8);
            case "cpu_creative" -> 1_000_000_000;
            default -> 0;
        };
    }

    private static int value(int index) {
        int[] values = remote;
        return values == null ? local(index) : values[index];
    }

    private static int local(int index) {
        return switch (index) {
            case 0 -> Config.memorySmallSize;
            case 1 -> Config.memoryMediumSize;
            case 2 -> Config.memoryLargeSize;
            case 3 -> Config.hardDriveSmallSize;
            case 4 -> Config.hardDriveMediumSize;
            case 5 -> Config.hardDriveLargeSize;
            case 6 -> Config.floppySize;
            case 7 -> Config.riscvCycleBudgetPerSecond;
            case 8 -> Config.z80CycleBudgetPerSecond;
            default -> 0;
        };
    }

    static int[] current() {
        int[] values = new int[COUNT];
        for (int i = 0; i < COUNT; i++) values[i] = local(i);
        return values;
    }

    static void apply(int[] values) {
        remote = values;
    }
}
