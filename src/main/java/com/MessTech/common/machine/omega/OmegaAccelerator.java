package com.MessTech.common.machine.omega;

import static gregtech.common.tileentities.machines.multi.beamcrafting.MTELargeHadronCollider.BOOST_MAGMATTER;
import static gregtech.common.tileentities.machines.multi.beamcrafting.MTELargeHadronCollider.BOOST_NONE;
import static gregtech.common.tileentities.machines.multi.beamcrafting.MTELargeHadronCollider.COLLISION_ENERGY_MULTIPLIER;
import static gregtech.common.tileentities.machines.multi.beamcrafting.MTELargeHadronCollider.MASSLESS_PARTICLE_THRESHOLD;
import static gregtech.common.tileentities.machines.multi.beamcrafting.MTELargeHadronCollider.RATE_NERF_CUTOFF;
import static gregtech.common.tileentities.machines.multi.beamcrafting.MTELargeHadronCollider.RATE_SCALE_FACTOR;

import java.util.Arrays;

import javax.annotation.Nullable;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.enums.TickTime;
import gregtech.api.objects.XSTR;
import gregtech.common.tileentities.machines.multi.beamcrafting.LHCModule;
import gregtech.common.tileentities.machines.multi.beamcrafting.MTEHatchAdvancedOutputBeamline;
import gregtech.common.tileentities.machines.multi.beamcrafting.MTELargeHadronCollider;
import gtnhlanth.common.beamline.BeamInformation;
import gtnhlanth.common.beamline.Particle;

/** One LHC cycle per second. Only a paid cycle may change the circulating beam or roll outputs. */
public final class OmegaAccelerator {

    public static final long MAX_TARGET_EV = 10_000_000_000_000L;
    public static final int MAX_CYCLES = 10_000;
    private static final float MAX_KEV = MAX_TARGET_EV / 1000L;
    private static final int HALF_UNITS_PER_PARTICLE = 7;
    // Both BeamInformation.rate and FluidStack.amount are signed ints.
    private static final int MAX_RATE = (int) (2L * Integer.MAX_VALUE / HALF_UNITS_PER_PARTICLE);
    private static final LHCModule[] MODULES = { LHCModule.EM, LHCModule.Weak, LHCModule.Strong, LHCModule.Grav };
    private static final int PORTS = MODULES.length * 2;
    private static final String OVERFLOW = "messtech.omega.beam.overflow";

    public record Step(long eut, @Nullable FluidStack booster, boolean collision) {}

    private record State(BeamInformation source, float energyKeV, int rate, int cycle, int boost, boolean colliding) {}

    private State current;
    private State proposed;
    private Step pending;
    private long pendingTargetEV;
    private int pendingTargetCycles;
    private String failure = "";
    private final byte[] halves = new byte[PORTS * Particle.VALUES.length];

    public boolean isColliding() {
        return current != null && current.colliding;
    }

    public float energyKeV() {
        return current == null ? 0 : current.energyKeV;
    }

    public int rate() {
        return current == null ? 0 : current.rate;
    }

    public int cycle() {
        return current == null ? 0 : current.cycle;
    }

    public String failureKey() {
        return failure;
    }

    /** A restored in-flight cycle already paid its booster. Resume the remaining ticks without consuming it again. */
    @Nullable
    public Step pendingStep() {
        return pending;
    }

    public void cancelStep() {
        proposed = null;
        pending = null;
    }

    public void reset() {
        current = null;
        cancelStep();
        failure = "";
    }

    @Nullable
    private Step fail(String key) {
        reset();
        failure = key;
        return null;
    }

    /**
     * Quote positive EU/t for the next 20 ticks and the fluid required up front. The first cycle captures the
     * source. As on GT5U's LHC, reaching the energy target switches the remaining acceleration cycles to rate
     * growth. One final transition cycle locks in the beam before the first collision.
     */
    @Nullable
    public Step plan(@Nullable BeamInformation source, long targetEV, int targetCycles, int boostMode) {
        if (source == null || source.getRate() <= 0
            || !Float.isFinite(source.getEnergy())
            || source.getEnergy() <= 0
            || !Float.isFinite(source.getFocus())) return fail("gtnhlanth.noparticle");
        if (current != null && !sameSource(current.source, source)) return fail("gtnhlanth.inputinterrupt");
        if (!source.getParticle()
            .canAccelerate()) return fail("gtnhlanth.noaccel");
        if (source.getRate() > MAX_RATE) return fail(OVERFLOW);

        int boost = current == null ? Math.clamp(boostMode, BOOST_NONE, BOOST_MAGMATTER) : current.boost;
        int initialRate = current == null ? source.getRate() : current.rate;
        int nextRate = initialRate;
        int nextCycle = cycle();
        float energy = energyKeV();
        boolean collision = isColliding();
        boolean ready = collision;
        if (current == null) {
            energy = boost == BOOST_NONE ? Math.min(MAX_KEV, source.getEnergy()) : MAX_KEV;
        } else if (collision || nextCycle >= Math.clamp(targetCycles, 0, MAX_CYCLES)) {
            ready = true;
        } else {
            if (energy < Math.clamp(targetEV, 1L, MAX_TARGET_EV) / 1000D) {
                float gain = (float) MTELargeHadronCollider.perCycleEnergyGainKeV(nextCycle, TickTime.SECOND);
                energy = Math.min(MAX_KEV, energy + gain);
            } else {
                nextRate = accelerateRate(initialRate, boost);
                if (nextRate > MAX_RATE) return fail(OVERFLOW);
            }
            nextCycle++;
        }

        long eut = MTELargeHadronCollider.perCyclePowerCost(nextRate, nextCycle);
        FluidStack fluid = null;
        if (boost != BOOST_NONE) {
            fluid = MTELargeHadronCollider.boostFluidStack(boost, initialRate);
            if (fluid == null) return fail("gtnhlanth.boostinterrupt");
        }
        failure = "";
        proposed = new State(source, energy, nextRate, nextCycle, boost, ready);
        pending = new Step(eut, fluid, collision);
        pendingTargetEV = targetEV;
        pendingTargetCycles = targetCycles;
        return pending;
    }

    private static boolean sameSource(BeamInformation a, BeamInformation b) {
        // GT5U's isEqual converts the rates to floats, losing low bits on high-rate beams.
        return a.getRate() == b.getRate() && a.isEqual(b);
    }

    private static int accelerateRate(int rate, int boost) {
        if (rate < RATE_NERF_CUTOFF) return (int) Math.ceil(rate * RATE_SCALE_FACTOR);
        double extra = Math.pow(rate * (RATE_SCALE_FACTOR - 1), MTELargeHadronCollider.rateNerfPowerForBoost(boost));
        return rate + (int) Math.ceil(extra);
    }

    /** Consume the most recent quote exactly once, returning one nullable packet per physical output port. */
    public BeamInformation[] commit(Step step, MTEHatchAdvancedOutputBeamline[] outputs) {
        BeamInformation[] packets = new BeamInformation[PORTS];
        if (step == null || step != pending) return packets;
        current = proposed;
        cancelStep();
        if (!step.collision) return packets;

        float energy = current.energyKeV * COLLISION_ENERGY_MULTIPLIER;
        // GT5U compares float MeV thresholds. A double conversion rejects exact hits such as 105660 keV (muon).
        float collisionMeV = energy / 1000F;
        for (int port = 0; port < PORTS; port++) {
            if (outputs[port] == null) continue;
            Particle particle = roll(MODULES[port / 2], collisionMeV);
            // A disabled particle still participates in the draw. Filtering it away must not reweight rare outputs.
            if (particle == null || !Boolean.TRUE.equals(
                outputs[port].getParticleMap()
                    .get(particle)))
                continue;
            int slot = port * Particle.VALUES.length + particle.getId();
            long halfUnits = (long) current.rate * HALF_UNITS_PER_PARTICLE + halves[slot];
            halves[slot] = (byte) (halfUnits & 1);
            packets[port] = new BeamInformation(
                energy,
                (int) (halfUnits / 2),
                particle.getId(),
                current.source.getFocus());
        }
        return packets;
    }

    private static Particle roll(LHCModule module, float mev) {
        int total = 0;
        for (Particle p : module.acceptedParticles) {
            total += weight(p, mev);
        }
        if (total == 0) return null;
        int draw = XSTR.XSTR_INSTANCE.nextInt(total);
        for (Particle p : module.acceptedParticles) {
            draw -= weight(p, mev);
            if (draw < 0) return p;
        }
        return null;
    }

    private static int weight(Particle particle, float mev) {
        if (mev < Math.max(particle.getMass(), MASSLESS_PARTICLE_THRESHOLD)) return 0;
        return Math.max(0, particle.getLHCWeight());
    }

    public void save(NBTTagCompound root) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setByteArray("halfUnits", halves.clone());
        // The very first (capture) step can be interrupted before there is a committed beam.
        State active = current == null ? proposed : current;
        if (active != null) {
            tag.setInteger("particle", active.source.getParticleId());
            tag.setFloat("focus", active.source.getFocus());
            tag.setFloat("sourceKeV", active.source.getEnergy());
            tag.setInteger("sourceRate", active.source.getRate());
        }
        if (current != null) {
            tag.setFloat("keV", current.energyKeV);
            tag.setInteger("rate", current.rate);
            tag.setInteger("cycle", current.cycle);
            tag.setInteger("boost", current.boost);
            tag.setBoolean("colliding", current.colliding);
        }
        if (pending != null) {
            // Recompute the exact proposal from its frozen inputs. Never trust a saved EU/t or a future beam rate.
            NBTTagCompound request = new NBTTagCompound();
            request.setLong("targetEV", pendingTargetEV);
            request.setInteger("targetCycles", pendingTargetCycles);
            request.setInteger("boost", proposed.boost);
            tag.setTag("pending", request);
        }
        root.setTag("omegaAccelerator", tag);
    }

    public void load(NBTTagCompound root) {
        reset();
        NBTTagCompound tag = root.getCompoundTag("omegaAccelerator");
        Arrays.fill(halves, (byte) 0);
        byte[] stored = tag.getByteArray("halfUnits");
        int stride = stored.length / PORTS;
        for (int port = 0; port < PORTS; port++) {
            for (int i = 0; i < Math.min(stride, Particle.VALUES.length); i++) {
                halves[port * Particle.VALUES.length + i] = (byte) (stored[port * stride + i] & 1);
            }
        }
        if (!tag.hasKey("particle")) return;
        int id = tag.getInteger("particle");
        int sourceRate = tag.getInteger("sourceRate");
        float focus = tag.getFloat("focus");
        float sourceEnergy = tag.getFloat("sourceKeV");
        if (id < 0 || id >= Particle.VALUES.length
            || !Particle.VALUES[id].canAccelerate()
            || sourceRate <= 0
            || sourceRate > MAX_RATE
            || !Float.isFinite(focus)
            || !Float.isFinite(sourceEnergy)
            || sourceEnergy <= 0) {
            return;
        }
        BeamInformation source = new BeamInformation(sourceEnergy, sourceRate, id, focus);
        if (tag.hasKey("keV")) {
            float energy = tag.getFloat("keV");
            int rate = tag.getInteger("rate");
            int cycle = tag.getInteger("cycle");
            int boost = tag.getInteger("boost");
            if (!Float.isFinite(energy) || energy <= 0
                || energy > MAX_KEV
                || rate < sourceRate
                || rate > MAX_RATE
                || cycle < 0
                || cycle > MAX_CYCLES
                || boost < BOOST_NONE
                || boost > BOOST_MAGMATTER) return;
            current = new State(source, energy, rate, cycle, boost, tag.getBoolean("colliding"));
        }
        if (tag.hasKey("pending", 10)) {
            NBTTagCompound request = tag.getCompoundTag("pending");
            plan(source, request.getLong("targetEV"), request.getInteger("targetCycles"), request.getInteger("boost"));
        }
    }
}
