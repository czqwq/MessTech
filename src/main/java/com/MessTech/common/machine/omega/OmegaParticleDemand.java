package com.MessTech.common.machine.omega;

import net.minecraft.nbt.NBTTagCompound;

import gregtech.loaders.postload.recipes.beamcrafter.BeamCrafterMetadata;
import gtnhlanth.common.beamline.Particle;

/** One already-paid Beam Craft batch. Both inputs may be the same species. */
public final class OmegaParticleDemand {

    private final int first, second;
    private final long total;
    private long remainingFirst, remainingSecond;
    private boolean offeredFirst, offeredSecond;

    public OmegaParticleDemand(BeamCrafterMetadata meta, int parallel) {
        this(meta.particleID_A, meta.particleID_B, (long) meta.amount_A * parallel, (long) meta.amount_B * parallel);
    }

    OmegaParticleDemand(int first, int second, long amountA, long amountB) {
        this.first = first;
        this.second = second;
        remainingFirst = amountA;
        remainingSecond = amountB;
        total = remainingFirst + remainingSecond;
    }

    private OmegaParticleDemand(NBTTagCompound tag) {
        first = tag.getInteger("idA");
        second = tag.getInteger("idB");
        remainingFirst = tag.getLong("needA");
        remainingSecond = tag.getLong("needB");
        total = tag.getLong("total");
        offeredFirst = tag.getBoolean("offeredA");
        offeredSecond = tag.getBoolean("offeredB");
    }

    public static OmegaParticleDemand read(NBTTagCompound tag) {
        return read(tag, Particle.VALUES.length);
    }

    static OmegaParticleDemand read(NBTTagCompound tag, int species) {
        OmegaParticleDemand demand = new OmegaParticleDemand(tag);
        if (!tag.hasKey("needA") || !tag.hasKey("needB")
            || !tag.hasKey("idA")
            || !tag.hasKey("idB")
            || demand.first < 0
            || demand.first >= species
            || demand.second < 0
            || demand.second >= species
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
        tag.setBoolean("offeredA", offeredFirst);
        tag.setBoolean("offeredB", offeredSecond);
    }

    public long missing(int id) {
        return (first == id ? remainingFirst : 0L) + (second == id ? remainingSecond : 0L);
    }

    public long total() {
        return total;
    }

    public long delivered() {
        return total - remainingFirst - remainingSecond;
    }

    /** Reserve both species together, counting a repeated species only once. Never modify a failed quote. */
    boolean reserve(long[] available) {
        if (remainingFirst + remainingSecond == 0 || available[first] < missing(first)
            || available[second] < remainingSecond) return false;
        available[first] -= remainingFirst;
        available[second] -= remainingSecond;
        return true;
    }

    void deliverReserved() {
        remainingFirst = remainingSecond = 0;
    }

    /** Small packets may arrive out of phase. Give a large batch its turn once both species have been offered. */
    void takePartial(long[] stock, OmegaParticleDemand[] workers, int capacity) {
        if (remainingFirst + remainingSecond == 0) return;
        // A newly enabled worker or an old offer must not split the last packet of a batch already in
        // progress. A complete set was tried first, and unrelated recipes may still use spare stock.
        if (delivered() == 0) {
            for (OmegaParticleDemand other : workers) {
                if (other == null || other == this || other.delivered() == 0 || other.delivered() == other.total)
                    continue;
                if ((first == other.first && second == other.second)
                    || (first == other.second && second == other.first)) return;
            }
        }
        offeredFirst |= stock[first] > 0;
        offeredSecond |= stock[second] > 0;
        boolean accumulating = remainingFirst == 0 || remainingSecond == 0 || offeredFirst && offeredSecond;
        remainingFirst -= take(first, remainingFirst, stock, workers, capacity, accumulating);
        remainingSecond -= take(second, remainingSecond, stock, workers, capacity, accumulating);
        if (accumulating) offeredFirst = offeredSecond = false;
    }

    private long take(int id, long amount, long[] stock, OmegaParticleDemand[] workers, int capacity,
        boolean accumulating) {
        if (amount == 0 || stock[id] == 0) return 0;
        long offered = stock[id];
        if (!accumulating) {
            // With no sign of the other ingredient, leave contested particles for a viable pair.
            for (OmegaParticleDemand other : workers) {
                if (other != null && other != this && other.missing(id) > 0) {
                    offered = Math.max(0, offered - capacity);
                    break;
                }
            }
        }
        long taken = Math.min(amount, offered);
        stock[id] -= taken;
        return taken;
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
