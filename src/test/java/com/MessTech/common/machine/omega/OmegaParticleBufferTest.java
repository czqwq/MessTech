package com.MessTech.common.machine.omega;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class OmegaParticleBufferTest {

    private static final int ELECTRON = 0, PROTON = 1, NEUTRON = 2;
    private static final int CAPACITY = 2_000_000_000;
    private final OmegaParticleBuffer buffer = new OmegaParticleBuffer(3, CAPACITY, 4);
    private final OmegaParticleDemand[] workers = new OmegaParticleDemand[4];

    private static OmegaParticleDemand leptons(int parallel) {
        return new OmegaParticleDemand(ELECTRON, ELECTRON, 20L * parallel, 20L * parallel);
    }

    @Test
    public void missingProtonsCannotPreemptAnEntireFundedBatch() {
        OmegaParticleDemand hydrogen = new OmegaParticleDemand(PROTON, ELECTRON, 120, 720);
        OmegaParticleDemand neon = leptons(2);
        buffer.receive(ELECTRON, 80);
        buffer.beginMatching();
        assertFalse(buffer.reserve(hydrogen));
        assertEquals(2, buffer.parallelLimit(ELECTRON, ELECTRON, 20, 20));
        assertTrue(buffer.reserve(neon));
        assertEquals(0, buffer.parallelLimit(ELECTRON, ELECTRON, 20, 20));
        assertEquals(80, buffer.stored(ELECTRON));
        buffer.deliver(1, neon);
        workers[0] = hydrogen;
        workers[1] = neon;
        buffer.distribute(workers);
        assertEquals(80, neon.delivered());
        assertEquals(0, hydrogen.delivered());
        assertEquals(0, buffer.stored(ELECTRON));
    }

    @Test
    public void aFailedStockingExtractionDoesNotConsumeTheQuoteOrAdvancePriority() {
        buffer.receive(ELECTRON, 80);
        buffer.beginMatching();
        OmegaParticleDemand paid = leptons(1);
        assertTrue(buffer.reserve(paid));
        buffer.deliver(0, paid);
        OmegaParticleDemand failed = leptons(1);
        assertTrue(buffer.reserve(failed));
        // The second input window failed. Its deferred delivery is discarded.
        buffer.beginMatching();
        assertEquals(40, paid.delivered());
        assertEquals(0, failed.delivered());
        assertEquals(40, buffer.stored(ELECTRON));
        assertEquals(1, buffer.parallelLimit(ELECTRON, ELECTRON, 20, 20));
        assertArrayEquals(new int[] { 1, 2, 3, 0 }, buffer.serviceOrder());
    }

    @Test
    public void periodicReturnsAlternateEvenWithUnrelatedContinuousWork() {
        workers[0] = leptons(1);
        workers[1] = leptons(1);
        int[] completed = new int[2];
        for (int tick = 1; tick <= 16_000; tick++) {
            if (tick % 80 == 0) buffer.receive(ELECTRON, 20);
            workers[3] = new OmegaParticleDemand(PROTON, NEUTRON, 1, 1);
            buffer.receive(PROTON, 1);
            buffer.receive(NEUTRON, 1);
            buffer.distribute(workers);
            for (int i = 0; i < 2; i++) {
                if (workers[i].progress() == workers[i].progressLimit()) {
                    completed[i]++;
                    workers[i] = leptons(1);
                }
            }
        }
        assertArrayEquals(new int[] { 50, 50 }, completed);
        assertEquals(0, buffer.stored(ELECTRON));
    }

    @Test
    public void aLargeSingleSpeciesBatchCanAccumulateWhileSmallRecipesCompete() {
        workers[0] = new OmegaParticleDemand(ELECTRON, ELECTRON, 3000, 3000);
        workers[1] = leptons(1);
        for (int packet = 0; packet < 150; packet++) {
            buffer.receive(ELECTRON, 40);
            buffer.distribute(workers);
        }
        assertEquals(6000, workers[0].delivered());
        assertEquals(0, workers[1].delivered());
        workers[0] = new OmegaParticleDemand(ELECTRON, ELECTRON, 3000, 3000);
        buffer.receive(ELECTRON, 40);
        buffer.distribute(workers);
        assertEquals(40, workers[1].delivered());
    }

    @Test
    public void aPairArrivingInTwoDifferentCyclesCompletesOneWorker() {
        workers[0] = new OmegaParticleDemand(PROTON, NEUTRON, 20, 20);
        workers[1] = new OmegaParticleDemand(NEUTRON, PROTON, 20, 20);
        buffer.returnBeam(PROTON, 20);
        buffer.distribute(workers);
        for (int i = 0; i < 19; i++) buffer.distribute(workers);
        buffer.returnBeam(NEUTRON, 20);
        buffer.distribute(workers);
        assertEquals(40, workers[0].progress());
        assertEquals(0, workers[1].progress());
        assertEquals(0, buffer.stored(PROTON));
        assertEquals(0, buffer.stored(NEUTRON));
    }

    @Test
    public void staggeredPacketsCannotSplitOneHydrogenRecipeAcrossTwoWorkers() {
        workers[0] = new OmegaParticleDemand(PROTON, ELECTRON, 120, 720);
        workers[1] = new OmegaParticleDemand(ELECTRON, PROTON, 720, 120);
        for (int[] packet : new int[][] { { PROTON, 60 }, { ELECTRON, 100 }, { ELECTRON, 620 }, { PROTON, 60 } }) {
            buffer.receive(packet[0], packet[1]);
            for (int tick = 0; tick < 20; tick++) buffer.distribute(workers);
        }
        assertEquals(840, workers[0].delivered());
        assertEquals(0, workers[1].delivered());
        assertEquals(0, buffer.stored(PROTON) + buffer.stored(ELECTRON));
    }

    @Test
    public void enablingAnEarlierWorkerCannotStealTheLastPartialPacket() {
        workers[1] = leptons(1);
        buffer.receive(ELECTRON, 20);
        buffer.distribute(workers);
        workers[0] = leptons(1);
        buffer.receive(ELECTRON, 20);
        buffer.distribute(workers);
        assertEquals(40, workers[1].delivered());
        assertEquals(0, workers[0].delivered());
    }

    @Test
    public void anAbsentSpeciesDoesNotHoldUpAnUnrelatedPair() {
        workers[0] = new OmegaParticleDemand(PROTON, ELECTRON, 120, 720);
        workers[1] = new OmegaParticleDemand(PROTON, NEUTRON, 20, 20);
        buffer.receive(PROTON, 120);
        buffer.distribute(workers);
        buffer.receive(NEUTRON, 20);
        buffer.distribute(workers);
        assertEquals(40, workers[1].delivered());
        assertEquals(100, buffer.stored(PROTON) + workers[0].delivered());
    }

    @Test
    public void mixedLargeAndSmallRecipesShareSynchronousAndStaggeredPackets() {
        for (boolean staggered : new boolean[] { false, true }) {
            OmegaParticleBuffer pool = new OmegaParticleBuffer(3, CAPACITY, 4);
            int[] batches = new int[3];
            for (int cycle = 0; cycle < 750; cycle++) {
                if (workers[0] == null) workers[0] = new OmegaParticleDemand(PROTON, ELECTRON, 120, 720);
                if (workers[1] == null) workers[1] = leptons(1);
                if (workers[2] == null) workers[2] = new OmegaParticleDemand(PROTON, NEUTRON, 20, 20);
                pool.receive(ELECTRON, 20);
                if (staggered) pool.distribute(workers);
                pool.receive(PROTON, 20);
                pool.receive(NEUTRON, 20);
                pool.distribute(workers);
                for (int i = 0; i < batches.length; i++) {
                    if (workers[i].delivered() == workers[i].total()) {
                        batches[i]++;
                        workers[i] = null;
                    }
                }
            }
            for (int count : batches) assertTrue(count > 0);
            long accounted = batches[0] * 840L + batches[1] * 40L + batches[2] * 40L;
            for (int id = 0; id < 3; id++) accounted += pool.stored(id);
            for (OmegaParticleDemand worker : workers) if (worker != null) accounted += worker.delivered();
            assertEquals(750 * 60L, accounted);
            Arrays.fill(workers, null);
        }
    }

    @Test
    public void automaticReturnsShareOneTickAndOnlySurplusLeavesItsPort() {
        workers[0] = new OmegaParticleDemand(PROTON, NEUTRON, 20, 20);
        buffer.receive(PROTON, CAPACITY - 10);
        buffer.returnBeam(PROTON, 20);
        buffer.returnBeam(PROTON, 20);
        buffer.returnBeam(NEUTRON, 20);
        buffer.distribute(workers);
        assertEquals(40, workers[0].delivered());
        assertEquals(10, buffer.overflow(PROTON, 20));
        assertEquals(0, buffer.overflow(PROTON, 20));
        assertEquals(0, buffer.overflow(NEUTRON, 20));
        assertEquals(CAPACITY, buffer.stored(PROTON));
    }

    @Test
    public void simultaneousLargeBeamsDoNotOverflowIntStorage() {
        buffer.receive(ELECTRON, CAPACITY);
        for (int i = 0; i < 8; i++) buffer.returnBeam(ELECTRON, CAPACITY);
        buffer.distribute(workers);
        for (int i = 0; i < 8; i++) assertEquals(CAPACITY, buffer.overflow(ELECTRON, CAPACITY));
        assertEquals(CAPACITY, buffer.stored(ELECTRON));
    }

    @Test
    public void savesKeepPartialDeliveryAndOrderAndAcceptLegacyCursors() {
        NBTTagCompound legacy = new NBTTagCompound();
        legacy.setInteger("omegaFirst", 2);
        legacy.setIntArray("omegaStock", new int[] { 39, 20, 0 });
        buffer.load(legacy);
        assertArrayEquals(new int[] { 2, 3, 0, 1 }, buffer.serviceOrder());
        workers[2] = leptons(1);
        workers[0] = new OmegaParticleDemand(PROTON, PROTON, 5, 5);
        buffer.distribute(workers);
        NBTTagCompound saved = new NBTTagCompound();
        buffer.save(saved);
        workers[2].write(saved);
        OmegaParticleBuffer restored = new OmegaParticleBuffer(3, CAPACITY, 4);
        restored.load(saved);
        assertArrayEquals(new int[] { 2, 3, 1, 0 }, restored.serviceOrder());
        assertEquals(10, restored.stored(PROTON));
        workers[2] = OmegaParticleDemand.read(saved, 3);
        assertEquals(39, workers[2].delivered());
        restored.receive(ELECTRON, 1);
        restored.distribute(workers);
        assertEquals(40, workers[2].progress());
        saved.setLong("needB", 41);
        assertNull(OmegaParticleDemand.read(saved, 3));
    }

    @Test
    public void parallelCapAndLongProgressKeepTheirExactLastParticle() {
        buffer.receive(PROTON, 8192);
        buffer.receive(NEUTRON, 8200);
        buffer.beginMatching();
        assertEquals(4096, buffer.parallelLimit(PROTON, NEUTRON, 2, 2));
        workers[0] = new OmegaParticleDemand(ELECTRON, ELECTRON, CAPACITY, CAPACITY);
        buffer.receive(ELECTRON, CAPACITY);
        buffer.distribute(workers);
        buffer.receive(ELECTRON, CAPACITY - 1);
        buffer.distribute(workers);
        assertEquals(3_999_999_999L, workers[0].delivered());
        assertTrue(workers[0].progress() < workers[0].progressLimit());
        buffer.receive(ELECTRON, 1);
        buffer.distribute(workers);
        assertEquals(4_000_000_000L, workers[0].total());
        assertEquals(Integer.MAX_VALUE, workers[0].progress());
    }
}
