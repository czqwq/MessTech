/* SPDX-License-Identifier: MIT */

package li.cil.oc2.net;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import io.netty.buffer.ByteBuf;
import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.energy.Energy;
import li.cil.oc2.energy.Energy.ItemCosts;
import li.cil.oc2.media.MediaImages;

/** Per-connection item tooltip values. The client never replaces its local or integrated server configuration. */
public final class DisplayConfig {

    static final int COUNT = 9;
    private static volatile int[] remote;
    private static volatile Costs costs;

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

    public static int capacity(ItemStack stack) {
        String kind = Content.id(stack);
        int size = capacity(kind);
        if (kind.startsWith("memory_")) return Content.memoryCapacity(stack, size);
        if (!Content.media(kind) || !stack.hasTagCompound()) return size;
        int stored = stack.getTagCompound()
            .getInteger("oc2Capacity");
        if (stored > 0 && stored <= Config.MEDIA_SIZE_LIMIT) return stored;
        MediaImages.Descriptor image = MediaImages.describe(Content.image(stack));
        return image == null ? size : Math.max(size, image.size);
    }

    public static int frequency(String id) {
        return switch (id) {
            case "cpu_riscv" -> value(7);
            case "cpu_z80" -> value(8);
            case "cpu_creative" -> 1_000_000_000;
            default -> 0;
        };
    }

    public static int frequency(ItemStack stack) {
        int maximum = frequency(Content.id(stack));
        if (maximum == 0 || !stack.hasTagCompound()
            || !stack.getTagCompound()
                .hasKey("oc2", 10))
            return maximum;
        NBTTagCompound cpu = stack.getTagCompound()
            .getCompoundTag("oc2");
        return cpu.hasKey("frequency", 3) ? Math.max(20, Math.min(maximum, cpu.getInteger("frequency"))) : maximum;
    }

    /** Use the remote CPU limits and image catalog even when the local pack has different defaults. */
    public static int itemCost(ItemStack stack) {
        Costs current = costs;
        ItemCosts pricing = current == null ? ItemCosts.current() : current.values();
        int base = frequency("cpu_z80".equals(Content.id(stack)) ? "cpu_z80" : "cpu_riscv");
        return Energy.itemCost(stack, pricing, capacity(stack), frequency(stack), base);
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
        if (values == null) costs = null;
    }

    public static int robotCapacity() {
        Costs current = costs;
        return current == null ? Config.robotEnergyStorage : current.robotCapacity();
    }

    static void applyCosts(Costs values) {
        costs = values;
    }

    /** A separate optional frame preserves the original capacity and clock packet for older peers. */
    record Costs(int robotCapacity, ItemCosts values) {

        static Costs current() {
            return new Costs(Config.robotEnergyStorage, ItemCosts.current());
        }

        void write(ByteBuf out) {
            out.writeInt(robotCapacity)
                .writeBoolean(values.enabled());
            out.writeInt(values.riscv())
                .writeInt(values.z80());
            out.writeDouble(values.memory())
                .writeDouble(values.drive());
            out.writeInt(values.redstone())
                .writeInt(values.serial())
                .writeInt(values.network());
            out.writeInt(values.tunnel())
                .writeInt(values.file())
                .writeInt(values.sound())
                .writeInt(values.block());
        }

        static Costs read(ByteBuf in) {
            if (in.readableBytes() != 10 * Integer.BYTES + 1 + 2 * Double.BYTES) return null;
            int capacity = in.readInt();
            int enabled = in.readUnsignedByte();
            if (capacity < 0 || enabled > 1) return null;
            ItemCosts value = new ItemCosts(
                enabled != 0,
                in.readInt(),
                in.readInt(),
                in.readDouble(),
                in.readDouble(),
                in.readInt(),
                in.readInt(),
                in.readInt(),
                in.readInt(),
                in.readInt(),
                in.readInt(),
                in.readInt());
            if (!Double.isFinite(value.memory()) || !Double.isFinite(value.drive())
                || value.memory() < 0
                || value.drive() < 0
                || value.riscv() < 0
                || value.z80() < 0
                || value.redstone() < 0
                || value.serial() < 0
                || value.network() < 0
                || value.tunnel() < 0
                || value.file() < 0
                || value.sound() < 0
                || value.block() < 0) return null;
            return new Costs(capacity, value);
        }
    }
}
