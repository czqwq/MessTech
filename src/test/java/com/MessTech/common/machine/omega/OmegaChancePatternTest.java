package com.MessTech.common.machine.omega;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.junit.Test;

import com.MessTech.common.machine.omega.OmegaChancePattern.Roll;

import appeng.api.storage.data.IAEStack;
import gregtech.common.tileentities.machines.IDualInputInventory;

public class OmegaChancePatternTest {

    @Test
    public void mirrorsExcludeOrdinaryAndOtherPatternCopiesOfTheSameIngredient() {
        var mirrors = new OmegaChancePattern.Sources();
        IDualInputInventory first = new Buffer(), second = new Buffer();
        Supply pattern = new Supply("hydrogen", 2_000);
        Supply ordinary = new Supply("hydrogen", 8_000);
        Supply other = new Supply("hydrogen", 2_000);
        mirrors.add(first, List.of(pattern), Set.of());
        mirrors.add(second, List.of(other), Set.of());
        Set<Object> chosen = Collections.newSetFromMap(new IdentityHashMap<>());
        Supply[] inputs = { ordinary, other, pattern };
        assertTrue(mirrors.include(first, inputs, s -> s.name.equals("hydrogen"), chosen));
        assertEquals(1, chosen.size());
        assertTrue(chosen.contains(pattern));
        assertFalse(chosen.contains(other));
        assertFalse(chosen.contains(ordinary));
    }

    @Test
    public void onePatternCanUseBothMirrorsAndSupplementMissingIngredientsFromOrdinaryInputs() {
        var mirrors = new OmegaChancePattern.Sources();
        IDualInputInventory source = new Buffer();
        Supply item = new Supply("unknown", 1), fluid = new Supply("duranium", 40);
        Supply supplement = new Supply("external", 5);
        mirrors.add(source, List.of(item), Set.of());
        mirrors.add(source, List.of(fluid), Set.of());
        Supply[] inputs = { item, fluid, supplement };
        Set<Object> chosen = Collections.newSetFromMap(new IdentityHashMap<>());
        assertTrue(mirrors.include(source, inputs, item::equals, chosen));
        assertTrue(mirrors.include(source, inputs, fluid::equals, chosen));
        assertFalse(mirrors.include(source, inputs, supplement::equals, chosen));
        assertEquals(3, chosen.size());
        assertTrue(chosen.contains(supplement));
    }

    @Test
    public void aSharedUpgradeCannotDiluteTheAmountLearnedPerRun() throws ReflectiveOperationException {
        Supply internal = new Supply("hydrogen", 2_000);
        Supply shared = new Supply("hydrogen", 8_000);
        Supply internalItem = new Supply("unknown", 1), equalSharedItem = new Supply("unknown", 1);
        Buffer buffer = new Buffer(new Hatch(equalSharedItem, shared));
        Set<?> extra = OmegaChancePattern.SharedSlots.load(Buffer.class)
            .read(buffer);
        assertTrue(extra.contains(equalSharedItem));
        assertFalse(extra.contains(internalItem));
        var sources = new OmegaChancePattern.Sources();
        Supply[] inputs = { internal, shared, internalItem, equalSharedItem };
        sources.add(buffer, List.of(inputs), extra);
        Set<Object> chosen = Collections.newSetFromMap(new IdentityHashMap<>());
        assertTrue(sources.include(buffer, inputs, s -> s.name.equals("hydrogen"), chosen));
        assertEquals(
            2_000,
            chosen.stream()
                .mapToInt(s -> ((Supply) s).amount)
                .sum());
        assertTrue(sources.include(buffer, inputs, internalItem::equals, chosen));
        assertTrue(chosen.contains(internalItem));
        assertFalse(chosen.contains(equalSharedItem));
    }

    public record Supply(String name, int amount) {}

    public record Shared(Supply item, Supply fluid) {

        public Supply[] getItems() {
            return new Supply[] { item };
        }

        public Supply[] getFluid() {
            return new Supply[] { fluid };
        }
    }

    public static final class Hatch {

        public final Shared shared;

        Hatch(Supply item, Supply fluid) {
            shared = new Shared(item, fluid);
        }
    }

    public record Buffer(Hatch hatch) implements IDualInputInventory {

        Buffer() {
            this(null);
        }

        @Override
        public boolean isEmpty() {
            return false;
        }

        @Override
        public ItemStack[] getItemInputs() {
            throw new AssertionError("A mirror must use only its exposed side");
        }

        @Override
        public FluidStack[] getFluidInputs() {
            throw new AssertionError("A mirror must use only its exposed side");
        }
    }

    @Test
    public void twoWorkersReportOnlyTheirOwnShareOfOnePatternBuffer() {
        List<IAEStack<?>> full = List.of(stack("fluid:hydrogen", 10_000), stack("item:circuit", 1));
        List<IAEStack<?>> middle = List.of(stack("item:circuit", 1), stack("fluid:hydrogen", 4_000));
        List<IAEStack<?>> end = List.of(stack("item:circuit", 1));
        List<Roll> paid = new ArrayList<>();
        ItemStack[] firstProducts = new ItemStack[1];
        FluidStack[] secondProducts = new FluidStack[1];
        Runnable first = OmegaChancePattern.pendingReport(full, middle, 3, firstProducts, new FluidStack[0], paid::add);
        Runnable second = OmegaChancePattern.pendingReport(middle, end, 2, new ItemStack[0], secondProducts, paid::add);
        assertTrue(paid.isEmpty());
        assertEquals(
            10_000,
            full.get(0)
                .getStackSize());
        middle.get(1)
            .setStackSize(0);
        first.run();
        second.run();
        assertEquals(2, paid.size());
        assertHydrogen(paid.get(0), 3, 6_000);
        assertHydrogen(paid.get(1), 2, 4_000);
        assertSame(
            firstProducts,
            paid.get(0)
                .items());
        assertSame(
            secondProducts,
            paid.get(1)
                .fluids());
    }

    @Test
    public void aMissStillReportsThePaidRunsExactlyOnce() {
        List<Roll> paid = new ArrayList<>();
        Runnable miss = OmegaChancePattern.pendingReport(
            List.of(stack("fluid:hydrogen", 10_000)),
            List.of(),
            5,
            new ItemStack[0],
            new FluidStack[0],
            paid::add);
        miss.run();
        miss.run();
        assertEquals(1, paid.size());
        Roll roll = paid.get(0);
        assertHydrogen(roll, 5, 10_000);
        assertEquals(0, roll.items().length);
        assertEquals(0, roll.fluids().length);
    }

    @Test
    public void sharedStockAloneDoesNotCountAsPatternConsumption() {
        // The hatch excludes shared stock from both snapshots, even if a recipe consumed some of it.
        Runnable unchanged = OmegaChancePattern.pendingReport(
            List.of(stack("item:circuit", 1), stack("fluid:hydrogen", 2_000)),
            List.of(stack("fluid:hydrogen", 2_000), stack("item:circuit", 1)),
            1,
            new ItemStack[1],
            new FluidStack[0],
            roll -> fail("No input from this pattern was used"));
        unchanged.run();
    }

    private static void assertHydrogen(Roll roll, int parallel, long amount) {
        assertEquals(parallel, roll.parallel());
        assertEquals(
            1,
            roll.used()
                .size());
        IAEStack<?> used = roll.used()
            .get(0);
        assertTrue(used.isSameType(stack("fluid:hydrogen", 1)));
        assertEquals(amount, used.getStackSize());
    }

    private static IAEStack<?> stack(String type, long amount) {
        return (IAEStack<?>) Proxy.newProxyInstance(
            IAEStack.class.getClassLoader(),
            new Class<?>[] { IAEStack.class },
            new StackState(type, amount));
    }

    private static final class StackState implements InvocationHandler {

        private final String type;
        private long amount;

        StackState(String type, long amount) {
            this.type = type;
            this.amount = amount;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "isItem" -> type.startsWith("item:");
                case "isSameType" -> type.equals(((StackState) Proxy.getInvocationHandler(args[0])).type);
                case "getStackSize" -> amount;
                case "setStackSize" -> {
                    amount = (long) args[0];
                    yield proxy;
                }
                case "copy" -> stack(type, amount);
                default -> throw new UnsupportedOperationException(method.getName());
            };
        }
    }
}
