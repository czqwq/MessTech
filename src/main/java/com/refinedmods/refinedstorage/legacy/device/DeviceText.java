package com.refinedmods.refinedstorage.legacy.device;

import java.text.NumberFormat;
import java.util.Locale;

import net.minecraft.util.StatCollector;

import com.refinedmods.refinedstorage.legacy.RSContent;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
final class DeviceText {

    private static final String[] SUFFIX = { "", "k", "M", "G", "T", "P", "E" };
    private static final String[] COMPARISONS = { ">=", ">", "=", "<", "<=", "!=" };
    private static final NumberFormat FORMAT = NumberFormat.getIntegerInstance(Locale.ROOT);

    private DeviceText() {}

    static String tr(String key, Object... args) {
        return StatCollector.translateToLocalFormatted("refinedstorage.device." + key, args);
    }

    static String number(long value) {
        return FORMAT.format(value);
    }

    static String compact(long value) {
        if (value < 1000) return Long.toString(value);
        int i = 0;
        long remainder = 0;
        while (value >= 1000 && i < SUFFIX.length - 1) {
            remainder = value % 1000;
            value /= 1000;
            i++;
        }
        String decimal = value < 10 && remainder >= 100 ? "." + remainder / 100 : "";
        return value + decimal + SUFFIX[i];
    }

    static String compare(int value) {
        return COMPARISONS[value < 0 || value >= COMPARISONS.length ? 0 : value];
    }

    static boolean isStorage(String id) {
        return RSContent.isStorageBlock(id) || id.equals("disk_drive") || id.equals("external_storage");
    }
}
