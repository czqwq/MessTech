package com.MessTech.common.conduit;

import net.minecraft.nbt.NBTTagCompound;

import com.enderio.core.common.util.DyeColor;

import crazypants.enderio.machine.RedstoneControlMode;
import thaumcraft.api.aspects.Aspect;

/** Per-face extraction control and independent insertion/extraction ghost filters. */
public class MTEssentiaPortSettings {

    public static final int FILTER_SIZE = 8;
    public RedstoneControlMode redstone = RedstoneControlMode.ON;
    public DyeColor signalColor = DyeColor.RED;
    public DyeColor inputColor = DyeColor.GREEN;
    public DyeColor outputColor = DyeColor.GREEN;
    public boolean inputBlacklist;
    public boolean outputBlacklist;
    public final Aspect[] input = new Aspect[FILTER_SIZE];
    public final Aspect[] output = new Aspect[FILTER_SIZE];

    public boolean allows(Aspect aspect, boolean extracting) {
        if (aspect == null) return false;
        Aspect[] filter = extracting ? input : output;
        boolean empty = true;
        for (Aspect entry : filter) {
            if (entry != null) empty = false;
            if (entry == aspect) return !(extracting ? inputBlacklist : outputBlacklist);
        }
        return empty || (extracting ? inputBlacklist : outputBlacklist);
    }

    public NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("redstone", redstone.ordinal());
        tag.setInteger("signalColor", signalColor.ordinal());
        tag.setInteger("inputColor", inputColor.ordinal());
        tag.setInteger("outputColor", outputColor.ordinal());
        tag.setBoolean("inputBlacklist", inputBlacklist);
        tag.setBoolean("outputBlacklist", outputBlacklist);
        for (int i = 0; i < FILTER_SIZE; i++) {
            if (input[i] != null) tag.setString("input" + i, input[i].getTag());
            if (output[i] != null) tag.setString("output" + i, output[i].getTag());
        }
        return tag;
    }

    public static MTEssentiaPortSettings read(NBTTagCompound tag) {
        MTEssentiaPortSettings settings = new MTEssentiaPortSettings();
        int mode = tag.getInteger("redstone");
        int color = tag.getInteger("signalColor");
        if (tag.hasKey("redstone") && mode >= 0 && mode < RedstoneControlMode.VALUES.length)
            settings.redstone = RedstoneControlMode.VALUES[mode];
        if (tag.hasKey("signalColor") && color >= 0 && color < DyeColor.VALUES.length)
            settings.signalColor = DyeColor.VALUES[color];
        settings.inputBlacklist = tag.getBoolean("inputBlacklist");
        settings.inputColor = readColor(tag, "inputColor");
        settings.outputColor = readColor(tag, "outputColor");
        settings.outputBlacklist = tag.getBoolean("outputBlacklist");
        for (int i = 0; i < FILTER_SIZE; i++) {
            settings.input[i] = Aspect.getAspect(tag.getString("input" + i));
            settings.output[i] = Aspect.getAspect(tag.getString("output" + i));
        }
        return settings;
    }

    private static DyeColor readColor(NBTTagCompound tag, String key) {
        int color = tag.getInteger(key);
        return tag.hasKey(key) && color >= 0 && color < DyeColor.VALUES.length ? DyeColor.VALUES[color]
            : DyeColor.GREEN;
    }
}
