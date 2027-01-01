package com.MessTech.common.machine.Base;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.stream.Stream;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import org.junit.Test;

import com.MessTech.init.Config;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import cpw.mods.fml.common.registry.RegistryDelegate;
import gregtech.api.interfaces.tileentity.IRecipeLockable;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SingleRecipeCheck;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.ParallelHelper;

/** Exercise the GT processing loop without registering blocks, fluids or recipe maps with FML. */
public class MTProcessingLogicTest {

    private static final Gson EMPTY = new GsonBuilder().excludeFieldsWithoutExposeAnnotation()
        .create();
    private static final Fluid SAMPLE = new Fluid("sample");
    private final GTRecipe recipe = EMPTY.fromJson("{}", GTRecipe.class);
    private final FluidStack stock = fluid(SAMPLE, 199, 1);
    private final Machine machine = new Machine();

    public MTProcessingLogicTest() {
        recipe.mInputs = recipe.mOutputs = new ItemStack[0];
        recipe.mFluidInputs = new FluidStack[] { fluid(SAMPLE, 1, 1) };
        recipe.mFluidOutputs = new FluidStack[0];
        recipe.mEUt = 100;
        recipe.mDuration = 1;
        machine.setInputItems()
            .setInputFluids(null, stock)
            .setAvailableVoltage(10_000)
            .setAvailableAmperage(1)
            .setMaxParallel(100);
    }

    private final class Machine extends MTProcessingLogic {

        int limit = Integer.MAX_VALUE;
        boolean reject;

        @Override
        protected Stream<GTRecipe> findRecipeMatches(RecipeMap<?> map) {
            return Stream.of(recipe);
        }

        @Override
        protected ParallelHelper createParallelHelper(GTRecipe candidate) {
            return ((MTParallelHelper) super.createParallelHelper(candidate)).setHardLimit(limit);
        }

        @Override
        protected CheckRecipeResult onRecipeStart(GTRecipe candidate) {
            return reject ? CheckRecipeResultRegistry.NO_RECIPE : CheckRecipeResultRegistry.SUCCESSFUL;
        }
    }

    @Test
    public void discountReachesHelperAndWrongFluidTagsDoNotPayForRecipes() {
        stock.amount = 15;
        machine.setInputFluids(stock, fluid(SAMPLE, 500, 2))
            .setEuModifier(0.5)
            .setAvailableVoltage(1_000);
        assertTrue(
            machine.process()
                .wasSuccessful());
        assertEquals(15, machine.getCurrentParallels());
        assertEquals(750, machine.getCalculatedEut());
        assertEquals(0, stock.amount);
    }

    @Test
    public void extraBatchPaysForAll199OperationsAndDebitsOnce() {
        machine.setBatchSize(128);
        assertTrue(
            machine.process()
                .wasSuccessful());
        assertEquals(199, machine.getCurrentParallels());
        assertEquals(2, machine.getDuration());
        assertEquals(9_950, machine.getCalculatedEut());
        assertEquals(0, stock.amount);
    }

    @Test
    public void rejectedStartAndOverflowLeaveInputsAndRecipeLockUntouched() throws Exception {
        Lockable lock = new Lockable();
        machine.setRecipeLocking(lock, true);
        machine.reject = true;
        assertSame(CheckRecipeResultRegistry.NO_RECIPE, machine.process());
        assertNull(lock.check);
        assertEquals(199, stock.amount);
        machine.reject = false;
        recipe.mDuration = Integer.MAX_VALUE;
        assertSame(CheckRecipeResultRegistry.DURATION_OVERFLOW, machine.process());
        assertNull(lock.check);
        assertEquals(199, stock.amount);
    }

    @Test
    public void oneBatchRespectsWirelessLimitAndRestoresConfiguration() {
        boolean previous = Config.machines.ENABLE_ONE_BATCH_CALCULATOR;
        try {
            Config.machines.ENABLE_ONE_BATCH_CALCULATOR = true;
            machine.limit = 9;
            machine.setAvailableVoltage(100)
                .setMaxParallel(1)
                .setBatchSize(128);
            assertTrue(
                machine.process()
                    .wasSuccessful());
            assertEquals(9, machine.getCurrentParallels());
            assertEquals(100, machine.getCalculatedEut());
            assertEquals(9, machine.getDuration());
            assertEquals(190, stock.amount);
        } finally {
            Config.machines.ENABLE_ONE_BATCH_CALCULATOR = previous;
        }
    }

    @Test
    public void lockedCheckSupportsMultipleIntSizedHatchesOfTheSameFluid() throws Exception {
        Lockable lock = new Lockable();
        machine.setRecipeLocking(lock, true);
        assertTrue(
            machine.process()
                .wasSuccessful());
        assertNotNull(lock.check);
        FluidStack first = fluid(SAMPLE, 1_500_000_000, 1);
        FluidStack second = fluid(SAMPLE, 1_500_000_000, 1);
        machine.setInputFluids(first, second);
        assertTrue(
            machine.process()
                .wasSuccessful());
        assertEquals(2_999_999_900L, (long) first.amount + second.amount);
    }

    @Test
    public void lockedPlatinumRecipeDebitsEveryHatchAt6000Parallel() throws Exception {
        int[] unit = { 138_000, 259_500, 186_000, 41_400, 3_333 };
        FluidStack[] hatches = new FluidStack[unit.length];
        recipe.mFluidInputs = new FluidStack[unit.length];
        for (int i = 0; i < unit.length; i++) {
            Fluid fluid = new Fluid("ingredient" + i);
            recipe.mFluidInputs[i] = fluid(fluid, unit[i], 1);
            hatches[i] = fluid(fluid, unit[i] * 6001, 1);
        }
        Lockable lock = new Lockable();
        machine.setRecipeLocking(lock, true)
            .setInputFluids(hatches)
            .setAvailableVoltage(recipe.mEUt)
            .setMaxParallel(1);
        assertTrue(
            machine.process()
                .wasSuccessful());
        assertNotNull(lock.check);
        assertEquals(1, machine.getCurrentParallels());
        machine.setMaxParallel(6000)
            .setAvailableVoltage(600_000);
        assertTrue(
            machine.process()
                .wasSuccessful());
        assertEquals(6000, machine.getCurrentParallels());
        for (FluidStack hatch : hatches) assertEquals(0, hatch.amount);
    }

    @Test
    public void convertedItemRequiresFluidSpaceButNoItemBus() {
        recipe.mOutputs = new ItemStack[] { new ItemStack(new Item(), 3) };
        MTParallelOutputs outputs = new MTParallelOutputs(recipe, 1, 1, 1, stack -> fluid(SAMPLE, 144, 1));
        IVoidable noHatches = (IVoidable) Proxy.newProxyInstance(
            IVoidable.class.getClassLoader(),
            new Class<?>[] { IVoidable.class },
            (proxy, method, args) -> {
                if (method.getName()
                    .equals("canDumpFluidToME")) return false;
                if (method.getName()
                    .equals("getOutputHatches")) {
                    assertEquals(432, ((FluidStack[]) args[0])[0].amount);
                    return Collections.emptyList();
                }
                throw new AssertionError(method);
            });
        assertTrue(
            outputs.protect(noHatches, true, true, 10)
                .isFluidFull());
        assertEquals(
            10,
            outputs.protect(noHatches, true, false, 10)
                .getMaxParallel());
    }

    @Test
    public void simulationAndInheritedCallbacksUseTheSameHelperState() {
        MTParallelHelper helper = new MTParallelHelper();
        helper.setRecipe(recipe)
            .setAvailableEUt(10_000)
            .setMaxParallel(100)
            .setItemInputs((ItemStack) null)
            .setFluidInputs(null, stock)
            .setMaxParallelCalculator((candidate, limit, fluids, items) -> 7)
            .setInputConsumer((candidate, count, fluids, items) -> fluids[1].amount -= count)
            .setConsumption(true)
            .build();
        assertEquals(7, helper.getCurrentParallel());
        assertEquals(192, stock.amount);
        new MTParallelHelper().setRecipe(recipe)
            .setAvailableEUt(10_000)
            .setItemInputs((ItemStack) null)
            .setFluidInputs(null, stock)
            .setConsumption(false)
            .build();
        assertEquals(192, stock.amount);
    }

    private static final class Lockable implements IRecipeLockable {

        final RecipeMap<?> map = EMPTY.fromJson("{}", RecipeMap.class);
        SingleRecipeCheck check;

        Lockable() throws Exception {
            Field name = RecipeMap.class.getDeclaredField("unlocalizedName");
            name.setAccessible(true);
            name.set(map, "test");
        }

        @Override
        public RecipeMap<?> getRecipeMap() {
            return map;
        }

        @Override
        public ItemStack getStackForm(long amount) {
            return null;
        }

        @Override
        public boolean supportsSingleRecipeLocking() {
            return true;
        }

        @Override
        public boolean isRecipeLockingEnabled() {
            return true;
        }

        @Override
        public void setRecipeLocking(boolean enabled) {}

        @Override
        public SingleRecipeCheck getSingleRecipeCheck() {
            return check;
        }

        @Override
        public void setSingleRecipeCheck(SingleRecipeCheck value) {
            check = value;
        }
    }

    // Use Forge's real isFluidEqual and isFluidStackIdentical. Only replace registry lookup and copying.
    private static FluidStack fluid(Fluid fluid, int amount, int tag) {
        TestFluid stack = EMPTY.fromJson("{}", TestFluid.class);
        try {
            Field field = FluidStack.class.getDeclaredField("fluidDelegate");
            field.setAccessible(true);
            field.set(stack, new RegistryDelegate.Delegate<>(fluid, Fluid.class));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        stack.amount = amount;
        stack.tag = new NBTTagCompound();
        stack.tag.setInteger("variant", tag);
        return stack;
    }

    private static final class TestFluid extends FluidStack {

        private TestFluid(FluidStack original) {
            super(original, 1);
        }

        @Override
        public FluidStack copy() {
            return MTProcessingLogicTest.fluid(getFluid(), amount, tag.getInteger("variant"));
        }

        @Override
        public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
            nbt.setString("FluidName", getFluid().getName());
            nbt.setInteger("Amount", amount);
            nbt.setTag("Tag", tag.copy());
            return nbt;
        }
    }
}
