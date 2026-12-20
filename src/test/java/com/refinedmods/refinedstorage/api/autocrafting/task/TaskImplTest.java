package com.refinedmods.refinedstorage.api.autocrafting.task;

import static com.refinedmods.refinedstorage.api.autocrafting.PatternBuilder.pattern;
import static com.refinedmods.refinedstorage.api.autocrafting.calculation.CancellationToken.NONE;
import static com.refinedmods.refinedstorage.api.autocrafting.craftability.IsCraftableCraftingCalculatorListener.binarySearchMaxAmount;
import static com.refinedmods.refinedstorage.api.autocrafting.preview.PreviewCraftingCalculatorListener.calculatePreview;
import static com.refinedmods.refinedstorage.api.autocrafting.preview.TreePreviewCraftingCalculatorListener.calculateTree;
import static com.refinedmods.refinedstorage.api.autocrafting.task.TaskPlanCraftingCalculatorListener.calculatePlan;
import static com.refinedmods.refinedstorage.api.core.Action.EXECUTE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.autocrafting.PatternRepository;
import com.refinedmods.refinedstorage.api.autocrafting.PatternRepositoryImpl;
import com.refinedmods.refinedstorage.api.autocrafting.PatternType;
import com.refinedmods.refinedstorage.api.autocrafting.calculation.CraftingCalculator;
import com.refinedmods.refinedstorage.api.autocrafting.calculation.CraftingCalculatorImpl;
import com.refinedmods.refinedstorage.api.autocrafting.preview.PreviewType;
import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceListImpl;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.StorageImpl;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.api.storage.root.RootStorageImpl;

/** JUnit 4 adaptation of upstream TaskImpl, Preview and Craftability tests. */
public class TaskImplTest {

    private enum Key implements ResourceKey {
        LOG,
        PLANKS,
        TABLE,
        ORE,
        INGOT
    }

    private static final ExternalPatternSinkProvider NO_SINKS = layout -> Collections.emptyList();
    private static final Pattern PLANKS = pattern().ingredient(Key.LOG, 1)
        .output(Key.PLANKS, 4)
        .build();
    private static final Pattern TABLE = pattern().ingredient(Key.PLANKS, 4)
        .output(Key.TABLE, 1)
        .build();
    private final RootStorage storage = new RootStorageImpl(MutableResourceListImpl.create(), new LinkedHashSet<>());

    public TaskImplTest() {
        storage.addSource(new StorageImpl());
    }

    private CraftingCalculator calculator(Pattern... patterns) {
        PatternRepository repository = new PatternRepositoryImpl();
        for (Pattern pattern : patterns) {
            repository.add(pattern, 0);
        }
        return new CraftingCalculatorImpl(repository, storage);
    }

    private TaskImpl start(CraftingCalculator calculator, Key key, long amount) {
        TaskPlan plan = calculatePlan(calculator, key, amount, NONE).get();
        TaskImpl task = new TaskImpl(plan, Actor.EMPTY, true);
        storage.addListener(task);
        assertEquals(TaskState.READY, task.getState());
        task.step(storage, NO_SINKS, StepBehavior.DEFAULT, TaskListener.EMPTY);
        assertEquals(TaskState.RUNNING, task.getState());
        return task;
    }

    @Test
    public void resumesMultistepCraftAndNeverRepeatsCompletedIterations() {
        storage.insert(Key.LOG, 1, EXECUTE, Actor.EMPTY);
        storage.insert(Key.PLANKS, 4, EXECUTE, Actor.EMPTY);
        CraftingCalculator calculator = calculator(PLANKS, TABLE);
        assertEquals(2L, binarySearchMaxAmount(calculator, Key.TABLE, NONE));
        assertEquals(PreviewType.MISSING_RESOURCES, calculatePreview(calculator, Key.TABLE, 3, NONE).type());
        assertFalse(calculatePlan(calculator, Key.TABLE, 3, NONE).isPresent());
        assertEquals(5L, storage.getStored());

        TaskImpl task = start(calculator, Key.TABLE, 2);
        assertEquals(0L, storage.getStored());
        task.step(storage, NO_SINKS, StepBehavior.DEFAULT, TaskListener.EMPTY);
        TaskSnapshot snapshot = task.createSnapshot();
        storage.removeListener(task);
        TaskImpl resumed = new TaskImpl(snapshot);
        storage.addListener(resumed);
        for (int i = 0; i < 4; i++) {
            resumed.step(storage, NO_SINKS, StepBehavior.DEFAULT, TaskListener.EMPTY);
        }
        assertEquals(TaskState.COMPLETED, resumed.getState());
        assertEquals(2L, storage.get(Key.TABLE));
        assertEquals(2L, storage.getStored());
        assertTrue(
            resumed.createSnapshot()
                .internalStorage()
                .isEmpty());
    }

    @Test
    public void cancellationRefundsReservedInputsAfterSnapshot() {
        storage.insert(Key.LOG, 3, EXECUTE, Actor.EMPTY);
        TaskImpl task = start(calculator(PLANKS, TABLE), Key.TABLE, 3);
        assertTrue(
            storage.getAll()
                .isEmpty());
        task.cancel();
        assertFalse(task.shouldNotify());
        assertEquals(TaskState.RETURNING_INTERNAL_STORAGE, task.getState());
        storage.removeListener(task);
        TaskImpl resumed = new TaskImpl(task.createSnapshot());
        storage.addListener(resumed);
        assertTrue(resumed.step(storage, NO_SINKS, StepBehavior.DEFAULT, TaskListener.EMPTY));
        assertEquals(TaskState.COMPLETED, resumed.getState());
        assertEquals(3L, storage.get(Key.LOG));
        assertTrue(
            resumed.createSnapshot()
                .internalStorage()
                .isEmpty());
    }

    @Test
    public void onlyClaimsProcessingOutputsForIterationsAlreadyDispatched() {
        storage.insert(Key.ORE, 6, EXECUTE, Actor.EMPTY);
        Pattern ingot = pattern(PatternType.EXTERNAL).ingredient(Key.ORE, 1)
            .output(Key.INGOT, 1)
            .build();
        CraftingCalculator calculator = calculator(ingot);
        Sink sink = new Sink();
        ExternalPatternSinkProvider sinks = layout -> Collections.singletonList(sink);
        Task first = start(calculator, Key.INGOT, 3);
        Task second = start(calculator, Key.INGOT, 3);
        first.step(storage, sinks, StepBehavior.DEFAULT, TaskListener.EMPTY);
        for (int i = 0; i < 3; i++) {
            second.step(storage, sinks, StepBehavior.DEFAULT, TaskListener.EMPTY);
        }
        assertEquals(4L, sink.accepted);
        storage.insert(Key.INGOT, 4, EXECUTE, Actor.EMPTY);
        first.step(storage, sinks, StepBehavior.DEFAULT, TaskListener.EMPTY);
        second.step(storage, sinks, StepBehavior.DEFAULT, TaskListener.EMPTY);
        assertEquals(TaskState.RUNNING, first.getState());
        assertEquals(TaskState.COMPLETED, second.getState());
        assertEquals(4L, storage.get(Key.INGOT));
    }

    @Test
    public void releasesAllCompletedProcessingLocksAfterBatchInsertionAndSave() {
        storage.insert(Key.ORE, 3, EXECUTE, Actor.EMPTY);
        Pattern ingot = pattern(PatternType.EXTERNAL).ingredient(Key.ORE, 1)
            .output(Key.INGOT, 1)
            .output(Key.INGOT, 1)
            .output(Key.TABLE, 1)
            .build();
        Sink sink = new Sink();
        ExternalPatternSinkProvider sinks = layout -> Collections.singletonList(sink);
        TaskImpl task = start(calculator(ingot), Key.INGOT, 6);
        for (int i = 0; i < 3; i++) {
            task.step(storage, sinks, StepBehavior.DEFAULT, TaskListener.EMPTY);
        }
        assertEquals(3L, sink.accepted);
        storage.insert(Key.INGOT, 5, EXECUTE, Actor.EMPTY);
        storage.insert(Key.TABLE, 3, EXECUTE, Actor.EMPTY);
        assertEquals(
            2.0 / 3.0,
            task.getStatus()
                .percentageCompleted(),
            1e-10);
        TaskSnapshot snapshot = task.createSnapshot();
        storage.removeListener(task);
        TaskImpl resumed = new TaskImpl(snapshot);
        storage.addListener(resumed);
        List<ExternalPatternSinkId> releases = new ArrayList<>();
        TaskListener listener = (pattern, sinkId) -> releases.add(sinkId);
        resumed.step(storage, sinks, StepBehavior.DEFAULT, listener);
        assertEquals(Arrays.asList(sink.id, sink.id), releases);
        assertEquals(
            3,
            snapshot.patterns()
                .get(ingot)
                .externalPattern()
                .pendingSinkIds()
                .size());
        storage.insert(Key.INGOT, 1, EXECUTE, Actor.EMPTY);
        resumed.step(storage, sinks, StepBehavior.DEFAULT, listener);
        assertEquals(Arrays.asList(sink.id, sink.id, sink.id), releases);
        assertEquals(TaskState.COMPLETED, resumed.getState());
        TaskSnapshot completed = resumed.createSnapshot();
        assertEquals(
            1,
            completed.completedPatterns()
                .size());
        assertEquals(
            1.0,
            new TaskImpl(completed).getStatus()
                .percentageCompleted(),
            0.0);
    }

    @Test
    public void cancelledTasksDoNotReserveResultsWhileRefundingInputs() {
        storage.insert(Key.ORE, 2, EXECUTE, Actor.EMPTY);
        Pattern ingot = pattern(PatternType.EXTERNAL).ingredient(Key.ORE, 1)
            .output(Key.INGOT, 1)
            .build();
        CraftingCalculator calculator = calculator(ingot);
        Sink sink = new Sink();
        ExternalPatternSinkProvider sinks = layout -> Collections.singletonList(sink);
        Task first = start(calculator, Key.INGOT, 1);
        Task second = start(calculator, Key.INGOT, 1);
        first.step(storage, sinks, StepBehavior.DEFAULT, TaskListener.EMPTY);
        second.step(storage, sinks, StepBehavior.DEFAULT, TaskListener.EMPTY);
        first.cancel();
        storage.insert(Key.INGOT, 1, EXECUTE, Actor.EMPTY);
        second.step(storage, sinks, StepBehavior.DEFAULT, TaskListener.EMPTY);
        assertEquals(TaskState.COMPLETED, second.getState());
    }

    @Test
    public void prioritizesEveryFallbackAndKeepsTiesInRegistrationOrder() {
        Pattern high = pattern().ingredient(Key.ORE, 1)
            .output(Key.TABLE, 1)
            .build();
        Pattern low = pattern().ingredient(Key.INGOT, 1)
            .output(Key.TABLE, 1)
            .build();
        Pattern middle = pattern().ingredient(Key.LOG, 1)
            .output(Key.TABLE, 1)
            .build();
        Pattern tie = pattern().ingredient(Key.LOG, 2)
            .output(Key.TABLE, 1)
            .output(Key.TABLE, 2)
            .build();
        PatternRepositoryImpl repository = new PatternRepositoryImpl();
        repository.add(high, 100);
        repository.add(low, 0);
        repository.add(middle, 50);
        repository.add(tie, 50);
        repository.update(TABLE, 200);
        assertEquals(Arrays.asList(high, middle, tie, low), repository.getByOutput(Key.TABLE));
        repository.update(low, 50);
        assertEquals(Arrays.asList(high, low, middle, tie), repository.getByOutput(Key.TABLE));
        repository.remove(tie);
        assertEquals(Arrays.asList(high, low, middle), repository.getByOutput(Key.TABLE));
    }

    @Test
    public void rejectsCyclesWithoutStartingTasks() {
        Pattern back = pattern().ingredient(Key.PLANKS, 4)
            .output(Key.LOG, 1)
            .build();
        CraftingCalculator calculator = calculator(PLANKS, back);
        assertEquals(PreviewType.CYCLE_DETECTED, calculatePreview(calculator, Key.PLANKS, 1, NONE).type());
        assertFalse(calculatePlan(calculator, Key.PLANKS, 1, NONE).isPresent());
    }

    @Test
    public void cancelsOverlyDeepAcyclicPatternsBeforeExhaustingTheServerStack() {
        PatternRepository repository = new PatternRepositoryImpl();
        ResourceKey output = Key.TABLE;
        for (int i = 0; i < 256; i++) {
            ResourceKey input = new ResourceKey() {};
            repository.add(
                pattern().ingredient(input, 1)
                    .output(output, 1)
                    .build(),
                0);
            output = input;
        }
        CraftingCalculator calculator = new CraftingCalculatorImpl(repository, storage);
        assertEquals(PreviewType.CANCELLED, calculatePreview(calculator, Key.TABLE, 1, NONE).type());
        assertFalse(calculatePlan(calculator, Key.TABLE, 1, NONE).isPresent());
    }

    @Test
    public void rejectsOverflowEvenWhenTheWrappedProductIsPositiveOrZero() {
        assertOverflow(PLANKS, Long.MAX_VALUE);
        assertOverflow(
            pattern().ingredient(Key.LOG, Long.MAX_VALUE)
                .output(Key.PLANKS, 1)
                .build(),
            3L);
        assertOverflow(
            pattern().ingredient(Key.LOG, 1L << 62)
                .output(Key.PLANKS, 1)
                .build(),
            4L);
        assertOverflow(
            pattern().ingredient(Key.LOG, 1)
                .output(Key.PLANKS, 1)
                .output(Key.PLANKS, Long.MAX_VALUE)
                .build(),
            1L);
        assertOverflow(
            pattern().ingredient(Key.LOG, 1)
                .output(Key.PLANKS, 1)
                .byproduct(Key.TABLE, Long.MAX_VALUE)
                .build(),
            2L);
    }

    private void assertOverflow(Pattern pattern, long amount) {
        CraftingCalculator calculator = calculator(pattern);
        assertEquals(PreviewType.OVERFLOW, calculatePreview(calculator, Key.PLANKS, amount, NONE).type());
        assertEquals(PreviewType.OVERFLOW, calculateTree(calculator, Key.PLANKS, amount, NONE).type());
        assertFalse(calculatePlan(calculator, Key.PLANKS, amount, NONE).isPresent());
    }

    @Test
    public void rejectsOverflowsAcrossTwoOtherwiseValidProcessingBranches() {
        storage.insert(Key.ORE, 2, EXECUTE, Actor.EMPTY);
        Pattern input = pattern(PatternType.EXTERNAL).ingredient(Key.ORE, 1)
            .output(Key.INGOT, 1L << 62)
            .build();
        Pattern output = pattern().ingredient(Key.INGOT, 1L << 62)
            .ingredient(Key.INGOT, 1L << 62)
            .output(Key.TABLE, 1)
            .build();
        CraftingCalculator calculator = calculator(input, output);
        assertEquals(PreviewType.OVERFLOW, calculatePreview(calculator, Key.TABLE, 1, NONE).type());
        assertEquals(PreviewType.OVERFLOW, calculateTree(calculator, Key.TABLE, 1, NONE).type());
        assertFalse(calculatePlan(calculator, Key.TABLE, 1, NONE).isPresent());
        assertEquals(2L, storage.get(Key.ORE));
    }

    @Test
    public void maximumCraftableCountCanReachLongLimit() {
        storage.insert(Key.LOG, Long.MAX_VALUE, EXECUTE, Actor.EMPTY);
        CraftingCalculator calculator = calculator(
            pattern().ingredient(Key.LOG, 1)
                .output(Key.PLANKS, 1)
                .build());
        assertEquals(Long.MAX_VALUE, binarySearchMaxAmount(calculator, Key.PLANKS, NONE));
        assertEquals(Long.MAX_VALUE - 3L, binarySearchMaxAmount(calculator(PLANKS), Key.PLANKS, NONE));
        Pattern expensive = pattern().ingredient(Key.LOG, 2)
            .output(Key.PLANKS, 1)
            .build();
        assertEquals(Long.MAX_VALUE / 2L, binarySearchMaxAmount(calculator(expensive), Key.PLANKS, NONE));
        assertEquals(Long.MAX_VALUE, storage.get(Key.LOG));
    }

    private static final class Sink implements ExternalPatternSink {

        private final ExternalPatternSinkId id = ExternalPatternSinkId.create();
        private long accepted;

        @Override
        public Result insertAll(Pattern pattern, Collection<ResourceAmount> resources, Action action) {
            if (action == EXECUTE) {
                for (ResourceAmount input : resources) {
                    assertEquals(Key.ORE, input.resource());
                    accepted += input.amount();
                }
            }
            return Result.ACCEPTED;
        }

        @Override
        public ExternalPatternSinkId getId() {
            return id;
        }

        @Override
        public ExternalPatternSinkDetails getDetails() {
            return null;
        }
    }
}
