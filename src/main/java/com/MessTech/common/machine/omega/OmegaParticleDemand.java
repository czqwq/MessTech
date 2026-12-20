package com.MessTech.common.machine.omega;

import net.minecraft.nbt.NBTTagCompound;

import gregtech.loaders.postload.recipes.beamcrafter.BeamCrafterMetadata;
import gtnhlanth.common.beamline.Particle;

/** One already-paid Beam Craft batch. Both inputs may be the same species. */
public final class OmegaParticleDemand {

    private final int first, second;
    private final long total;
    private long remainingFirst, remainingSecond;

    public OmegaParticleDemand(BeamCrafterMetadata meta, int parallel) {
        first = meta.particleID_A;
        second = meta.particleID_B;
        remainingFirst = (long) meta.amount_A * parallel;
        remainingSecond = (long) meta.amount_B * parallel;
        total = remainingFirst + remainingSecond;
    }

    private OmegaParticleDemand(NBTTagCompound tag) {
        first = tag.getInteger("idA");
        second = tag.getInteger("idB");
        remainingFirst = tag.getLong("needA");
        remainingSecond = tag.getLong("needB");
        total = tag.getLong("total");
    }

    public static OmegaParticleDemand read(NBTTagCompound tag) {
        OmegaParticleDemand demand = new OmegaParticleDemand(tag);
        if (!tag.hasKey("needA") || !tag.hasKey("needB")
            || !tag.hasKey("idA")
            || !tag.hasKey("idB")
            || demand.first < 0
            || demand.first >= Particle.VALUES.length
            || demand.second < 0
            || demand.second >= Particle.VALUES.length
            || demand.total <= 0
            || demand.remainingFirst < 0
            || demand.remainingSecond < 0
            || demand.remainingFirst > demand.total - demand.remainingSecond) return null;
        return demand;
    }

    public void write(NBTTagCompound tag) {
        tag.setInteger("idA", first);
        tag.setInteger("idB", second);
        tag.setLong("needA", remainingFirst);
        tag.setLong("needB", remainingSecond);
        tag.setLong("total", total);
    }

    public long missing(int id) {
        return (first == id ? remainingFirst : 0L) + (second == id ? remainingSecond : 0L);
    }

    /** Returns the unconsumed portion of a single beam. */
    public int accept(int id, int amount) {
        if (first == id) {
            int taken = (int) Math.min(remainingFirst, amount);
            remainingFirst -= taken;
            amount -= taken;
        }
        if (second == id) {
            int taken = (int) Math.min(remainingSecond, amount);
            remainingSecond -= taken;
            amount -= taken;
        }
        return amount;
    }

    public void takeFrom(int[] stock) {
        stock[first] = accept(first, stock[first]);
        if (first != second) stock[second] = accept(second, stock[second]);
    }

    public int progressLimit() {
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    /** Only an exact zero remainder can finish a task, even when the ratio would round up to one. */
    public int progress() {
        long left = remainingFirst + remainingSecond;
        int limit = progressLimit();
        if (left == 0) return limit;
        if (total <= Integer.MAX_VALUE) return (int) (total - left);
        return (int) Math.min(limit - 1, (total - left) * (double) limit / total);
    }
}
