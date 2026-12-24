/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.world;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import net.minecraft.block.Block;
import net.minecraft.block.BlockCauldron;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidBlock;
import net.minecraftforge.fluids.IFluidHandler;
import net.minecraftforge.fluids.IFluidTank;

import li.cil.oc2.OC2;

/** Adapts the sided Forge fluid protocol. Simulation never writes to the world or sends a real drain. */
final class Fluids {

    private static final int BUCKET = FluidContainerRegistry.BUCKET_VOLUME;

    private Fluids() {}

    static boolean empty(FluidStack stack) {
        return stack == null || stack.amount <= 0 || stack.getFluid() == null;
    }

    static FluidStack sized(FluidStack stack, int amount) {
        return new FluidStack(stack, amount);
    }

    interface Port {

        Object identity();

        default int size() {
            return 1;
        }

        FluidTankInfo info(int tank);

        FluidStack drain(int amount, FluidStack type, boolean execute);

        int fill(FluidStack stack, boolean execute);
    }

    static final class Handler implements Port {

        private final IFluidHandler handler;
        private final ForgeDirection face;
        private final BooleanSupplier writable;
        private FluidTankInfo[] tanks;

        Handler(IFluidHandler handler, ForgeDirection face) {
            this(handler, face, () -> true);
        }

        Handler(IFluidHandler handler, ForgeDirection face, BooleanSupplier writable) {
            this.handler = handler;
            this.face = face;
            this.writable = writable;
        }

        private boolean valid() {
            if (handler instanceof TileEntity tile && tile.isInvalid()) return false;
            return !(handler instanceof Entity entity) || !entity.isDead;
        }

        @Override
        public Object identity() {
            return handler;
        }

        @Override
        public int size() {
            if (!valid()) return 0;
            if (tanks == null) tanks = handler.getTankInfo(face);
            return tanks == null ? 0 : tanks.length;
        }

        @Override
        public FluidTankInfo info(int tank) {
            WorldDevices.check(tank, size());
            FluidTankInfo info = tanks[tank];
            return info == null ? new FluidTankInfo(null, 0) : info;
        }

        @Override
        public FluidStack drain(int amount, FluidStack type, boolean execute) {
            if (!valid() || amount <= 0 || !writable.getAsBoolean()) return null;
            if (type == null) {
                FluidStack sample = handler.drain(face, amount, false);
                if (empty(sample) || !handler.canDrain(face, sample.getFluid())) return null;
                if (!execute) return sample.copy();
                type = sample;
            }
            if (!handler.canDrain(face, type.getFluid())) return null;
            if (!execute) return handler.drain(face, sized(type, amount), false);
            tanks = null;
            long before = visibleAmount(type);
            try {
                return handler.drain(face, sized(type, amount), true);
            } catch (RuntimeException error) {
                long after = visibleAmount(type);
                if (before < 0 || after < 0 || before <= after) throw error;
                OC2.LOG.warn("Fluid handler failed after draining, using the visible change", error);
                return sized(type, (int) Math.min(amount, before - after));
            }
        }

        @Override
        public int fill(FluidStack stack, boolean execute) {
            if (!valid() || !writable.getAsBoolean() || !handler.canFill(face, stack.getFluid())) return 0;
            if (!execute) return handler.fill(face, stack.copy(), false);
            tanks = null;
            long before = visibleAmount(stack);
            try {
                return handler.fill(face, stack.copy(), true);
            } catch (RuntimeException error) {
                long after = visibleAmount(stack);
                OC2.LOG.warn("Fluid handler failed while filling, checking the visible change", error);
                // An opaque handler may have already accepted everything. Avoid a duplicate refund.
                if (before < 0 || after < 0) return stack.amount;
                return (int) Math.min(stack.amount, Math.max(0, after - before));
            }
        }

        private long visibleAmount(FluidStack type) {
            try {
                FluidTankInfo[] info = handler.getTankInfo(face);
                if (info == null || info.length == 0) return -1;
                long total = 0;
                for (FluidTankInfo tank : info) {
                    if (tank != null && !empty(tank.fluid) && tank.fluid.isFluidEqual(type)) total += tank.fluid.amount;
                }
                return total;
            } catch (RuntimeException ignored) {
                return -1;
            }
        }
    }

    /** A robot tank has one physical reservoir. External callers must also validate the robot on each operation. */
    static final class Tank implements Port {

        private final IFluidTank tank;
        private final BooleanSupplier available;
        private final Runnable changed;

        Tank(IFluidTank tank) {
            this(tank, () -> true, () -> {});
        }

        Tank(IFluidTank tank, BooleanSupplier available, Runnable changed) {
            this.tank = tank;
            this.available = available;
            this.changed = changed;
        }

        @Override
        public Object identity() {
            return tank;
        }

        @Override
        public int size() {
            return available.getAsBoolean() ? 1 : 0;
        }

        @Override
        public FluidTankInfo info(int index) {
            WorldDevices.check(index, size());
            FluidTankInfo info = tank.getInfo();
            return new FluidTankInfo(empty(info.fluid) ? null : info.fluid.copy(), info.capacity);
        }

        @Override
        public FluidStack drain(int amount, FluidStack type, boolean execute) {
            if (amount <= 0 || !available.getAsBoolean() || type != null && !type.isFluidEqual(tank.getFluid())) {
                return null;
            }
            FluidStack removed = tank.drain(amount, execute);
            if (execute && !empty(removed)) markChanged();
            return removed;
        }

        @Override
        public int fill(FluidStack stack, boolean execute) {
            if (empty(stack) || !available.getAsBoolean()) return 0;
            int amount = tank.fill(stack.copy(), execute);
            if (execute && amount > 0) markChanged();
            return amount;
        }

        private void markChanged() {
            try {
                changed.run();
            } catch (RuntimeException error) {
                OC2.LOG.warn("Robot failed to mark its chunk after changing the tank", error);
            }
        }
    }

    /** Net amounts at vanilla's four water levels are 0, 333, 666, 1000 mB. Never round a transfer upward. */
    static final class Cauldron implements Port {

        private final WorldAccess at;

        Cauldron(WorldAccess at) {
            this.at = at;
        }

        @Override
        public Object identity() {
            return at;
        }

        private int level() {
            if (at.block() != Blocks.cauldron) throw new IllegalStateException("cauldron removed");
            return Math.min(3, at.world.getBlockMetadata(at.x, at.y, at.z));
        }

        static int volume(int level) {
            return BUCKET * level / 3;
        }

        private boolean setLevel(int level) {
            try {
                ((BlockCauldron) Blocks.cauldron).func_150024_a(at.world, at.x, at.y, at.z, level);
            } catch (RuntimeException error) {
                // Vanilla writes the metadata before notifying comparators. A failing listener must not refund it.
                if (!at.loaded() || at.block() != Blocks.cauldron || level() != level) throw error;
                OC2.LOG.warn("Neighbor notification failed after setting cauldron level", error);
                return true;
            }
            return at.loaded() && at.block() == Blocks.cauldron && level() == level;
        }

        @Override
        public FluidTankInfo info(int tank) {
            WorldDevices.check(tank, 1);
            int amount = volume(level());
            return new FluidTankInfo(amount == 0 ? null : new FluidStack(FluidRegistry.WATER, amount), BUCKET);
        }

        @Override
        public FluidStack drain(int amount, FluidStack type, boolean execute) {
            if (!at.canNotifyNeighbors()
                || type != null && (type.getFluid() != FluidRegistry.WATER || type.tag != null)) {
                return null;
            }
            int current = level();
            for (int next = 0; next < current; next++) {
                int difference = volume(current) - volume(next);
                if (difference > amount) continue;
                if (execute && !setLevel(next)) return null;
                return new FluidStack(FluidRegistry.WATER, difference);
            }
            return null;
        }

        @Override
        public int fill(FluidStack stack, boolean execute) {
            if (!at.canNotifyNeighbors() || stack.getFluid() != FluidRegistry.WATER || stack.tag != null) return 0;
            int current = level();
            for (int next = 3; next > current; next--) {
                int difference = volume(next) - volume(current);
                if (difference > stack.amount) continue;
                if (execute && !setLevel(next)) return 0;
                return difference;
            }
            return 0;
        }
    }

    static final class OpenWorld implements Port {

        private final WorldAccess at;

        OpenWorld(WorldAccess at) {
            this.at = at;
        }

        static boolean supported(WorldAccess at) {
            Block block = at.block();
            return at.canNotifyNeighbors() && at.tile() == null
                && (block == Blocks.air || block == Blocks.water
                    || block == Blocks.flowing_water
                    || block == Blocks.lava
                    || block == Blocks.flowing_lava
                    || block instanceof IFluidBlock);
        }

        @Override
        public Object identity() {
            return at;
        }

        private FluidStack source() {
            Block block = at.block();
            if (block instanceof IFluidBlock liquid) {
                if (!liquid.canDrain(at.world, at.x, at.y, at.z)) return null;
                FluidStack sample = liquid.drain(at.world, at.x, at.y, at.z, false);
                return !empty(sample) && sample.amount == BUCKET ? sample : null;
            }
            if (at.world.getBlockMetadata(at.x, at.y, at.z) != 0) return null;
            if (block == Blocks.water || block == Blocks.flowing_water)
                return new FluidStack(FluidRegistry.WATER, BUCKET);
            if (block == Blocks.lava || block == Blocks.flowing_lava) return new FluidStack(FluidRegistry.LAVA, BUCKET);
            return null;
        }

        @Override
        public FluidTankInfo info(int tank) {
            WorldDevices.check(tank, 1);
            return new FluidTankInfo(source(), BUCKET);
        }

        @Override
        public FluidStack drain(int amount, FluidStack type, boolean execute) {
            if (amount < BUCKET || !supported(at)) return null;
            FluidStack sample = source();
            if (empty(sample) || type != null && !sample.isFluidEqual(type)) return null;
            if (!execute) return sample;
            Block block = at.block();
            int meta = at.world.getBlockMetadata(at.x, at.y, at.z);
            if (MinecraftForge.EVENT_BUS
                .post(new BlockEvent.BreakEvent(at.x, at.y, at.z, at.world, block, meta, at.player()))) return null;
            if (!supported(at) || at.block() != block || at.world.getBlockMetadata(at.x, at.y, at.z) != meta) {
                return null;
            }
            if (block instanceof IFluidBlock liquid) return liquid.drain(at.world, at.x, at.y, at.z, true);
            return at.world.setBlockToAir(at.x, at.y, at.z) ? sample : null;
        }

        @Override
        public int fill(FluidStack stack, boolean execute) {
            if (stack.amount < BUCKET || stack.tag != null || !supported(at) || !empty(source())) return 0;
            Fluid fluid = stack.getFluid();
            World world = at.world;
            if (fluid == FluidRegistry.WATER && world.provider.isHellWorld) return 0;
            Block place = fluid == FluidRegistry.WATER ? Blocks.flowing_water
                : fluid == FluidRegistry.LAVA ? Blocks.flowing_lava : fluid.getBlock();
            if (place != Blocks.flowing_water && place != Blocks.flowing_lava
                && (!(place instanceof IFluidBlock liquid) || liquid.getFluid() != fluid || place.hasTileEntity(0))) {
                return 0;
            }
            if (at.block() != Blocks.air && !at.block()
                .isReplaceable(world, at.x, at.y, at.z)) return 0;
            if (!execute) return BUCKET;
            BlockSnapshot before = BlockSnapshot.getBlockSnapshot(world, at.x, at.y, at.z);
            if (!world.setBlock(at.x, at.y, at.z, place, 0, 0)) return 0;
            boolean accepted = false;
            try {
                accepted = !ForgeEventFactory.onPlayerBlockPlace(at.player(), before, at.side.getOpposite())
                    .isCanceled();
            } finally {
                if (!accepted && at.loaded() && at.block() == place) {
                    world.restoringBlockSnapshots = true;
                    try {
                        before.restore(true, false);
                    } finally {
                        world.restoringBlockSnapshots = false;
                    }
                }
            }
            if (!accepted) return 0;
            if (at.loaded() && at.block() == place) {
                try {
                    world.markAndNotifyBlock(at.x, at.y, at.z, null, before.getReplacedBlock(), place, 3);
                } catch (RuntimeException error) {
                    OC2.LOG.warn("Neighbor notification failed after placing fluid", error);
                }
            }
            return BUCKET;
        }
    }

    /** Simulate the drain and both sides' granularity without mutating either endpoint. */
    static FluidStack plan(Port source, Port target, int amount, int sourceTank) {
        if (sourceTank < -1) throw new IllegalArgumentException("tank out of range: " + sourceTank);
        if (amount <= 0 || source.identity() == target.identity()) return null;
        return exact(source, target, sample(source, amount, sourceTank));
    }

    private static FluidStack sample(Port source, int amount, int sourceTank) {
        FluidStack requested = null;
        int limit = amount;
        if (sourceTank >= 0) {
            // Forge 1.7 handlers select by fluid, not physical tank. Restrict both type and visible amount.
            requested = source.info(sourceTank).fluid;
            if (empty(requested)) return null;
            limit = Math.min(requested.amount, amount);
        }
        FluidStack available = source.drain(limit, requested, false);
        if (empty(available) || requested != null && !available.isFluidEqual(requested)) return null;
        return sized(available, Math.min(available.amount, limit));
    }

    private static FluidStack exact(Port source, Port target, FluidStack offer) {
        if (empty(offer)) return null;
        int accepted = Math.min(offer.amount, target.fill(offer.copy(), false));
        if (accepted <= 0) return null;
        // A whole bucket or a cauldron level must not be split by a partially filled destination.
        FluidStack exact = source.drain(accepted, offer, false);
        if (empty(exact) || exact.amount > accepted || !offer.isFluidEqual(exact)) return null;
        if (exact.amount != accepted && target.fill(exact.copy(), false) != exact.amount) return null;
        return exact.copy();
    }

    static void restore(Port source, FluidStack removed, int remaining, Consumer<FluidStack> overflow) {
        if (remaining <= 0) return;
        int returned = 0;
        try {
            returned = Math.max(0, source.fill(sized(removed, remaining), true));
        } catch (RuntimeException error) {
            OC2.LOG.warn("Fluid handler refused rollback", error);
        }
        if (returned < remaining) overflow.accept(sized(removed, remaining - returned));
    }

    static int transfer(List<Port> sources, List<Port> targets, int amount, int sourceTank) {
        return transfer(
            sources,
            targets,
            amount,
            sourceTank,
            residual -> { throw new IllegalStateException("fluid container refused rollback"); });
    }

    static int transfer(List<Port> sources, List<Port> targets, int amount, int sourceTank,
        Consumer<FluidStack> overflow) {
        if (sources.isEmpty() || targets.isEmpty()) throw new IllegalArgumentException("no accessible fluid container");
        if (sourceTank < -1) throw new IllegalArgumentException("tank out of range: " + sourceTank);
        if (amount <= 0) return 0;
        boolean validTank = sourceTank < 0;
        for (Port source : sources) {
            if (sourceTank >= 0 && sourceTank >= source.size()) continue;
            validTank = true;
            FluidStack offer = sample(source, amount, sourceTank);
            if (empty(offer)) continue;
            for (Port target : targets) {
                if (source.identity() == target.identity()) continue;
                FluidStack exact = exact(source, target, offer);
                if (exact == null) continue;
                FluidStack removed = source.drain(exact.amount, offer, true);
                if (empty(removed)) return 0;
                int filled = 0;
                try {
                    if (offer.isFluidEqual(removed) && removed.amount <= exact.amount) {
                        filled = Math.max(0, Math.min(removed.amount, target.fill(removed.copy(), true)));
                    }
                    return filled;
                } finally {
                    restore(source, removed, removed.amount - filled, overflow);
                }
            }
        }
        if (!validTank) throw new IllegalArgumentException("tank out of range: " + sourceTank);
        return 0;
    }
}
