package com.MessTech.common.machine.omega;

import net.minecraft.nbt.NBTTagCompound;

/** Shared particles and service order for the target chamber. Only complete deliveries move a worker to the back. */
public final class OmegaParticleBuffer {

    private final int capacity;
    // All eight automatic returns can arrive at once. The excess is sent back out before saving.
    private final long[] stock;
    private final long[] available;
    private final int[] order;

    public OmegaParticleBuffer(int species, int capacity, int workers) {
        this.capacity = capacity;
        stock = new long[species];
        available = new long[species];
        order = new int[workers];
        for (int i = 0; i < workers; i++) order[i] = i;
    }

    public int stored(int id) {
        return id < 0 || id >= stock.length ? 0 : (int) Math.min(capacity, stock[id]);
    }

    public void receive(int id, int amount) {
        if (id >= 0 && id < stock.length && amount > 0) stock[id] = Math.min(capacity, stock[id] + amount);
    }

    public void returnBeam(int id, int amount) {
        stock[id] += amount;
    }

    /** Visit the returning ports in reverse order so earlier lanes retain priority for spare storage. */
    public int overflow(int id, int amount) {
        int excess = (int) Math.min(amount, Math.max(0, stock[id] - capacity));
        stock[id] -= excess;
        return excess;
    }

    public int[] serviceOrder() {
        return order.clone();
    }

    private void served(int index) {
        int worker = order[index];
        System.arraycopy(order, index + 1, order, index, order.length - index - 1);
        order[order.length - 1] = worker;
    }

    /** Called once per paid tick, with all deliveries for that tick already in the buffer. */
    public void distribute(OmegaParticleDemand[] workers) {
        for (int i = 0, end = order.length; i < end;) {
            OmegaParticleDemand demand = workers[order[i]];
            if (demand != null && demand.reserve(stock)) {
                demand.deliverReserved();
                served(i);
                end--;
            } else {
                if (demand != null) demand.takePartial(stock, workers, capacity);
                i++;
            }
        }
    }

    /** A failed material extraction discards these quotes without consuming any real particles. */
    public void beginMatching() {
        System.arraycopy(stock, 0, available, 0, stock.length);
    }

    public long parallelLimit(int first, int second, int amountA, int amountB) {
        if (first == second) return available[first] / ((long) amountA + amountB);
        return Math.min(available[first] / amountA, available[second] / amountB);
    }

    public boolean reserve(OmegaParticleDemand demand) {
        return demand.reserve(available);
    }

    /** Only after material settlement. The task itself still needs its first paid tick before it can finish. */
    public void deliver(int worker, OmegaParticleDemand demand) {
        if (!demand.reserve(stock)) return;
        demand.deliverReserved();
        for (int i = 0; i < order.length; i++) {
            if (order[i] == worker) {
                served(i);
                return;
            }
        }
    }

    public void save(NBTTagCompound tag) {
        int[] counts = new int[stock.length];
        for (int i = 0; i < counts.length; i++) counts[i] = stored(i);
        tag.setIntArray("omegaStock", counts);
        tag.setInteger("omegaFirst", order[0]);
        tag.setIntArray("omegaOrder", serviceOrder());
    }

    public void load(NBTTagCompound tag) {
        int[] saved = tag.getIntArray("omegaStock");
        for (int i = 0; i < stock.length; i++) stock[i] = i < saved.length ? Math.clamp(saved[i], 0, capacity) : 0;
        int first = Math.floorMod(tag.getInteger("omegaFirst"), order.length);
        for (int i = 0; i < order.length; i++) order[i] = (first + i) % order.length;
        int[] restored = tag.getIntArray("omegaOrder");
        if (restored.length != order.length) return;
        boolean[] seen = new boolean[order.length];
        for (int worker : restored) {
            if (worker < 0 || worker >= order.length || seen[worker]) return;
            seen[worker] = true;
        }
        System.arraycopy(restored, 0, order, 0, order.length);
    }
}
