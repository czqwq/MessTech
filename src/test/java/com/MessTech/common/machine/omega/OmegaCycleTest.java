package com.MessTech.common.machine.omega;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.MessTech.common.machine.MTOmegaHadronCollider;

public class OmegaCycleTest {

    @Test
    public void aHundredPaidTicksAllowOneHundredBatchesButOnlyFiveBeamSettlements() {
        int parallel = MTOmegaHadronCollider.MAX_PARALLEL;
        OmegaParticleDemand[] workers = new OmegaParticleDemand[MTOmegaHadronCollider.THREADS];
        OmegaParticleBuffer buffer = new OmegaParticleBuffer(1, MTOmegaHadronCollider.MAX_BUFFER, workers.length);
        buffer.receive(0, 100 * workers.length * 40 * parallel);
        int elapsed = 0, duration = 0, starts = 0, beams = 0, sounds = 0, finished = 0;
        // Tick zero opens GT's initial recipe window. A replacement receives no progress until the next paid tick.
        for (int tick = 0; tick <= 100; tick++) {
            if (tick > 0) {
                if (OmegaCycle.at(elapsed, duration) == OmegaCycle.LAST_TICK) {
                    assertEquals(0, tick % 20);
                    beams++;
                }
                buffer.distribute(workers);
                for (OmegaParticleDemand worker : workers) {
                    assertEquals(worker.progressLimit(), worker.progress());
                    finished += parallel;
                }
                if (++elapsed == duration) elapsed = duration = 0; // GT resets both before checkRecipe().
            }
            OmegaCycle phase = OmegaCycle.at(elapsed, duration);
            if (phase == OmegaCycle.IDLE) {
                duration = 20;
                starts++;
                assertFalse(
                    OmegaCycle.at(elapsed, duration)
                        .allowsWorkerCheck());
            } else assertTrue(phase.allowsWorkerCheck());
            if (OmegaCycle.at(elapsed, duration)
                .startsRing(tick > 0, true)) sounds++;
            if (tick == 100) break;
            buffer.beginMatching();
            for (int index : buffer.serviceOrder()) {
                assertTrue(buffer.parallelLimit(0, 0, 20, 20) >= parallel);
                workers[index] = new OmegaParticleDemand(0, 0, 20L * parallel, 20L * parallel);
                assertTrue(buffer.reserve(workers[index]));
                buffer.deliver(index, workers[index]);
            }
        }
        assertEquals(1_638_400, finished);
        assertEquals(5, beams);
        assertEquals(6, starts); // Including the next cycle, prepared by GT immediately after tick 100.
        assertEquals(1, sounds);
        assertEquals(0, buffer.stored(0));
    }

    @Test
    public void aFinalAutomaticReturnCanCompleteTheBatchBeforeGtResetsProgress() {
        OmegaParticleBuffer buffer = new OmegaParticleBuffer(2, 1_000, 1);
        OmegaParticleDemand[] workers = { new OmegaParticleDemand(0, 1, 120, 720) };
        buffer.receive(0, 120);
        for (int elapsed = 0; elapsed < 20; elapsed++) {
            if (OmegaCycle.at(elapsed, 20) == OmegaCycle.LAST_TICK) buffer.returnBeam(1, 720);
            buffer.distribute(workers);
            assertEquals(elapsed == 19 ? 840 : 120, workers[0].progress());
        }
    }

    @Test
    public void stoppedOrRestoredCyclesDoNotReplayStartupOrScheduleTwoChecks() {
        assertEquals(OmegaCycle.IDLE, OmegaCycle.at(0, 0));
        assertEquals(OmegaCycle.IDLE, OmegaCycle.at(-1, 20));
        assertEquals(OmegaCycle.IDLE, OmegaCycle.at(20, 20));
        assertEquals(OmegaCycle.IDLE, OmegaCycle.at(4, 10));
        assertFalse(OmegaCycle.IDLE.allowsWorkerCheck());
        assertFalse(
            OmegaCycle.at(0, 20)
                .startsRing(false, false));
        assertTrue(
            OmegaCycle.at(0, 20)
                .startsRing(false, true));
        assertFalse(
            OmegaCycle.at(0, 20)
                .startsRing(true, true));
        for (int saved = 1; saved < 20; saved++) {
            OmegaCycle phase = OmegaCycle.at(saved, 20);
            assertTrue(phase.allowsWorkerCheck());
            assertFalse(phase.startsRing(false, true));
            assertEquals(saved == 19, phase == OmegaCycle.LAST_TICK);
        }
    }
}
