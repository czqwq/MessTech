package com.refinedmods.refinedstorage.legacy.craft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.autocrafting.PatternBuilder;
import com.refinedmods.refinedstorage.api.autocrafting.PatternRepositoryImpl;
import com.refinedmods.refinedstorage.api.autocrafting.PatternType;
import com.refinedmods.refinedstorage.api.autocrafting.calculation.CancellationToken;
import com.refinedmods.refinedstorage.api.autocrafting.calculation.CraftingCalculatorImpl;
import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSink;
import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSinkDetails;
import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSinkId;
import com.refinedmods.refinedstorage.api.autocrafting.task.StepBehavior;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskImpl;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskListener;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskPlan;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskPlanCraftingCalculatorListener;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskSnapshot;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskState;
import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.StorageImpl;
import com.refinedmods.refinedstorage.api.storage.root.RootStorageImpl;

public class RSTaskCodecTest {

    // Keep these round trips independent of FML's live item and fluid registries.
    private enum Key implements ResourceKey {
        IRON,
        COPPER,
        PRODUCT,
        CONTAINER
    }

    private final RootStorageImpl storage = new RootStorageImpl();

    public RSTaskCodecTest() {
        storage.addSource(new StorageImpl());
    }

    private static NBTTagCompound encode(TaskSnapshot task) {
        return RSTaskCodec.write(task, key -> {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setString("Name", key.toString());
            return tag;
        });
    }

    private static TaskSnapshot decode(NBTTagCompound tag) {
        return RSTaskCodec.read(tag, key -> Key.valueOf(key.getString("Name")));
    }

    private static TaskImpl reload(TaskImpl task) throws IOException {
        NBTTagCompound tag = encode(task.createSnapshot());
        byte[] packed = CompressedStreamTools.compress(tag);
        TaskSnapshot restored = decode(CompressedStreamTools.readCompressed(new ByteArrayInputStream(packed)));
        assertEquals(tag, encode(restored));
        return new TaskImpl(restored);
    }

    private static TaskImpl task(Pattern pattern, Map<ResourceKey, Long> alternatives, long iterations, Actor actor) {
        TaskPlan.PatternPlan step = new TaskPlan.PatternPlan(true, iterations, Map.of(0, alternatives));
        List<ResourceAmount> requirements = new ArrayList<>();
        alternatives.forEach((key, amount) -> requirements.add(new ResourceAmount(key, amount)));
        return new TaskImpl(
            new TaskPlan(Key.PRODUCT, iterations * 2, pattern, Map.of(pattern, step), requirements),
            actor,
            true);
    }

    private static TaskImpl processing(long iterations) {
        Pattern pattern = PatternBuilder.pattern(PatternType.EXTERNAL)
            .ingredient(Key.IRON, 1)
            .output(Key.PRODUCT, 2)
            .build();
        return task(pattern, Map.of(Key.IRON, iterations), iterations, Actor.EMPTY);
    }

    private void step(TaskImpl task) {
        task.step(storage, layout -> List.of(), StepBehavior.DEFAULT, TaskListener.EMPTY);
    }

    @Test
    public void craftingResumesWithExhaustedFirstChoiceAndReturnsContainersExactlyOnce() throws IOException {
        Pattern pattern = PatternBuilder.pattern()
            .ingredient(1)
            .input(Key.IRON)
            .input(Key.COPPER)
            .end()
            .output(Key.PRODUCT, 2)
            .byproduct(Key.CONTAINER, 1)
            .build();
        Map<ResourceKey, Long> alternatives = new LinkedHashMap<>();
        alternatives.put(Key.COPPER, 1L);
        alternatives.put(Key.IRON, 1L);
        storage.insert(Key.IRON, 1, Action.EXECUTE, Actor.EMPTY);
        storage.insert(Key.COPPER, 1, Action.EXECUTE, Actor.EMPTY);
        TaskImpl original = task(pattern, alternatives, 2, () -> "测试玩家");
        TaskImpl running = reload(original);
        assertEquals(original.getId(), running.getId());
        assertEquals(
            "测试玩家",
            running.getActor()
                .getName());
        assertTrue(running.shouldNotify());
        step(running);
        step(running);
        TaskImpl restored = reload(running);
        Map<ResourceKey, Long> choices = restored.createSnapshot()
            .patterns()
            .get(pattern)
            .ingredients()
            .get(0);
        assertEquals(List.of(Key.COPPER, Key.IRON), new ArrayList<>(choices.keySet()));
        assertEquals(Long.valueOf(0), choices.get(Key.COPPER));
        assertEquals(Long.valueOf(1), choices.get(Key.IRON));
        step(restored);
        TaskImpl finished = reload(restored);
        assertEquals(TaskState.COMPLETED, finished.getState());
        assertEquals(
            1,
            finished.createSnapshot()
                .completedPatterns()
                .size());
        step(finished);
        assertEquals(0, storage.get(Key.COPPER));
        assertEquals(0, storage.get(Key.IRON));
        assertEquals(4, storage.get(Key.PRODUCT));
        assertEquals(2, storage.get(Key.CONTAINER));
    }

    @Test
    public void cancelledPartialExtractionRestoresLongQuantitiesExactlyOnce() throws IOException {
        long requested = 1L << 43;
        long available = requested - 27;
        storage.insert(Key.IRON, available, Action.EXECUTE, Actor.EMPTY);
        TaskImpl started = processing(requested);
        step(started);
        TaskImpl extracted = reload(started);
        assertSame(Actor.EMPTY, extracted.getActor());
        assertEquals(TaskState.EXTRACTING_INITIAL_RESOURCES, extracted.getState());
        assertEquals(requested * 2, extracted.getAmount());
        assertEquals(
            27,
            extracted.createSnapshot()
                .initialRequirements()
                .get(Key.IRON));
        assertEquals(
            available,
            extracted.createSnapshot()
                .internalStorage()
                .get(Key.IRON));
        extracted.cancel();
        TaskImpl cancelled = reload(extracted);
        assertTrue(
            cancelled.createSnapshot()
                .cancelled());
        assertFalse(cancelled.shouldNotify());
        step(cancelled);
        step(reload(cancelled));
        assertEquals(available, storage.get(Key.IRON));
        assertEquals(0, storage.get(Key.PRODUCT));
    }

    private record Sink(ExternalPatternSinkId id) implements ExternalPatternSink {

        @Override
        public Result insertAll(Pattern pattern, Collection<ResourceAmount> resources, Action action) {
            assertEquals(List.of(new ResourceAmount(Key.IRON, 1)), new ArrayList<>(resources));
            return Result.ACCEPTED;
        }

        @Override
        public ExternalPatternSinkId getId() {
            return id;
        }

        @Override
        public ExternalPatternSinkDetails getDetails() {
            return new RSCrafting.CraftLocation(-1, -320, 67, 144);
        }
    }

    @Test
    public void dispatchedIterationsReleaseTheRightMachinesAcrossTwoReloads() throws IOException {
        Sink a = new Sink(ExternalPatternSinkId.create());
        Sink b = new Sink(ExternalPatternSinkId.create());
        storage.insert(Key.IRON, 4, Action.EXECUTE, Actor.EMPTY);
        TaskImpl task = processing(4);
        step(task);
        for (Sink sink : List.of(a, a, b, a)) {
            task.step(storage, layout -> List.of(sink), StepBehavior.DEFAULT, TaskListener.EMPTY);
        }
        assertEquals(5, task.afterInsert(Key.PRODUCT, 5));
        TaskImpl restored = reload(task);
        TaskSnapshot.ExternalPatternSnapshot external = restored.createSnapshot()
            .patterns()
            .values()
            .iterator()
            .next()
            .externalPattern();
        assertEquals(
            3,
            external.expectedOutputs()
                .get(Key.PRODUCT));
        assertEquals(
            1,
            external.simulatedIterationInputs()
                .get(Key.IRON));
        assertEquals(ExternalPatternSink.Result.ACCEPTED, external.lastSinkResult());
        assertEquals(a.getDetails(), external.lastSinkDetails());
        assertEquals(0.5D, restored.getPercentageCompleted(), 0D);
        assertEquals(
            restored.getStatus()
                .percentageCompleted(),
            restored.getPercentageCompleted(),
            0D);
        assertTrue(external.interceptedAnythingSinceLastStep());
        List<ExternalPatternSinkId> releases = new ArrayList<>();
        TaskListener listener = (pattern, sink) -> releases.add(sink);
        restored.step(storage, layout -> List.of(), StepBehavior.DEFAULT, listener);
        assertEquals(List.of(a.id(), a.id()), releases);
        assertEquals(3, restored.afterInsert(Key.PRODUCT, 100));
        TaskImpl done = reload(restored);
        done.step(storage, layout -> List.of(), StepBehavior.DEFAULT, listener);
        assertEquals(List.of(a.id(), a.id(), b.id(), a.id()), releases);
        TaskImpl completed = reload(done);
        assertEquals(TaskState.COMPLETED, completed.getState());
        assertEquals(
            1,
            completed.createSnapshot()
                .completedPatterns()
                .size());
    }

    @Test
    public void plannedProcessingChildFeedsItsParentAfterReload() throws IOException {
        Pattern child = PatternBuilder.pattern(PatternType.EXTERNAL)
            .ingredient(Key.IRON, 1)
            .output(Key.COPPER, 3)
            .build();
        Pattern parent = PatternBuilder.pattern()
            .ingredient(Key.COPPER, 2)
            .output(Key.PRODUCT, 1)
            .build();
        PatternRepositoryImpl patterns = new PatternRepositoryImpl();
        patterns.add(child, 0);
        patterns.add(parent, 0);
        storage.insert(Key.IRON, 1, Action.EXECUTE, Actor.EMPTY);
        TaskPlan plan = TaskPlanCraftingCalculatorListener
            .calculatePlan(new CraftingCalculatorImpl(patterns, storage), Key.PRODUCT, 1, CancellationToken.NONE)
            .get();
        TaskImpl task = new TaskImpl(plan, Actor.EMPTY, false);
        step(task);
        Sink sink = new Sink(ExternalPatternSinkId.create());
        task.step(storage, layout -> List.of(sink), StepBehavior.DEFAULT, TaskListener.EMPTY);
        assertEquals(3, task.beforeInsert(Key.COPPER, 3));
        TaskImpl resumed = reload(task);
        assertEquals(
            List.of(parent, child),
            new ArrayList<>(
                resumed.createSnapshot()
                    .patterns()
                    .keySet()));
        assertEquals(
            3,
            resumed.createSnapshot()
                .internalStorage()
                .get(Key.COPPER));
        step(resumed);
        TaskImpl returning = reload(resumed);
        assertEquals(TaskState.RETURNING_INTERNAL_STORAGE, returning.getState());
        assertEquals(
            2,
            returning.createSnapshot()
                .completedPatterns()
                .size());
        step(returning);
        assertEquals(TaskState.COMPLETED, returning.getState());
        assertEquals(1, storage.get(Key.COPPER));
        assertEquals(1, storage.get(Key.PRODUCT));
        assertEquals(0, storage.get(Key.IRON));
    }

    private static NBTTagCompound pattern(NBTTagCompound tag) {
        return tag.getTagList("Patterns", NBT.TAG_COMPOUND)
            .getCompoundTagAt(0);
    }

    @Test
    public void unloadedMachineFindsOnlyItsOwnLivePendingLock() {
        Sink sink = new Sink(ExternalPatternSinkId.create());
        storage.insert(Key.IRON, 1, Action.EXECUTE, Actor.EMPTY);
        TaskImpl task = processing(1);
        step(task);
        task.step(storage, layout -> List.of(sink), StepBehavior.DEFAULT, TaskListener.EMPTY);
        NBTTagCompound job = new NBTTagCompound();
        job.setTag("Task", encode(task.createSnapshot()));
        NBTTagList jobs = new NBTTagList();
        jobs.appendTag(job);
        assertTrue(RSTaskCodec.pending(jobs, task.getId(), sink.id()));
        assertFalse(RSTaskCodec.pending(jobs, processing(1).getId(), sink.id()));
        assertFalse(RSTaskCodec.pending(jobs, task.getId(), ExternalPatternSinkId.create()));
        CraftJob live = new CraftJob(task, task.createSnapshot(), null, "queue");
        assertTrue(live.pending(sink.id()));
        assertTrue(live.cancel());
        assertFalse(live.cancel());
        assertFalse(live.pending(sink.id()));
        job.setTag("Task", encode(live.task.createSnapshot()));
        assertFalse(RSTaskCodec.pending(jobs, task.getId(), sink.id()));
    }

    @Test
    public void partialMachineAcceptanceReturnsOnlyTheRemainderAcrossReloads() throws IOException {
        storage.insert(Key.IRON, 2, Action.EXECUTE, Actor.EMPTY);
        TaskImpl task = processing(2);
        step(task);
        TaskSnapshot reserved = task.createSnapshot();
        CraftDelivery staged = new CraftDelivery(
            ExternalPatternSinkId.create(),
            reserved.patterns()
                .keySet()
                .iterator()
                .next(),
            2);
        staged.stage(List.of(new ResourceAmount(Key.COPPER, 5)));
        StorageImpl machine = new StorageImpl() {

            @Override
            public long insert(ResourceKey resource, long amount, Action action, Actor actor) {
                return super.insert(resource, Math.min(3, amount), action, actor);
            }
        };
        assertTrue(staged.send(machine));
        assertEquals(3, machine.getStored());
        TaskImpl refund = new TaskImpl(CraftJob.refund(reserved, List.of(staged)));
        assertFalse(refund.shouldNotify());
        assertEquals(
            2,
            refund.createSnapshot()
                .internalStorage()
                .get(Key.COPPER));
        storage.insert(Key.COPPER, Long.MAX_VALUE, Action.EXECUTE, Actor.EMPTY);
        step(refund);
        assertEquals(2, storage.get(Key.IRON));
        assertEquals(TaskState.RETURNING_INTERNAL_STORAGE, refund.getState());
        TaskImpl resumed = reload(refund);
        assertFalse(new CraftJob(resumed, resumed.createSnapshot(), null, "queue").canCancel());
        storage.extract(Key.COPPER, Long.MAX_VALUE, Action.EXECUTE, Actor.EMPTY);
        step(resumed);
        step(reload(resumed));
        assertEquals(TaskState.COMPLETED, resumed.getState());
        assertEquals(2, storage.get(Key.IRON));
        assertEquals(2, storage.get(Key.COPPER));
        assertEquals(5, storage.get(Key.COPPER) + machine.getStored());
    }

    @Test
    public void refundOverflowKeepsBothOriginalReservations() {
        storage.insert(Key.IRON, 1, Action.EXECUTE, Actor.EMPTY);
        TaskImpl task = processing(1);
        step(task);
        TaskSnapshot snapshot = task.createSnapshot();
        CraftDelivery staged = new CraftDelivery(
            ExternalPatternSinkId.create(),
            snapshot.patterns()
                .keySet()
                .iterator()
                .next(),
            2);
        staged.stage(List.of(new ResourceAmount(Key.IRON, Long.MAX_VALUE)));
        assertNull(CraftJob.refund(snapshot, List.of(staged)));
        assertEquals(
            1,
            snapshot.internalStorage()
                .get(Key.IRON));
        assertFalse(staged.empty());
    }

    @Test
    public void invalidStateCannotDiscardReservedResources() {
        storage.insert(Key.IRON, 1, Action.EXECUTE, Actor.EMPTY);
        TaskImpl task = processing(1);
        NBTTagCompound unreserved = encode(task.createSnapshot());
        unreserved.setString("State", TaskState.RUNNING.name());
        assertThrows(IllegalArgumentException.class, () -> decode(unreserved));
        step(task);
        NBTTagCompound reserved = encode(task.createSnapshot());
        reserved.setString("State", TaskState.COMPLETED.name());
        assertThrows(IllegalArgumentException.class, () -> decode(reserved));
        reserved.setString("State", TaskState.RUNNING.name());
        reserved.setBoolean("Cancelled", true);
        assertThrows(IllegalArgumentException.class, () -> decode(reserved));
    }

    @Test
    public void invalidAllocationsCannotBecomeFreeOutputs() {
        NBTTagCompound tag = encode(processing(4).createSnapshot());
        NBTTagList allocations = pattern(tag).getTagList("Allocations", NBT.TAG_COMPOUND);
        NBTTagCompound slot = allocations.getCompoundTagAt(0);
        NBTTagCompound choice = slot.getTagList("Choices", NBT.TAG_COMPOUND)
            .getCompoundTagAt(0);
        choice.setLong("Amount", 3);
        assertThrows(IllegalArgumentException.class, () -> decode(tag));
        choice.setLong("Amount", 4);
        slot.setInteger("Slot", -1);
        assertThrows(IllegalArgumentException.class, () -> decode(tag));
        allocations.removeTag(0);
        assertThrows(IllegalArgumentException.class, () -> decode(tag));
    }

    @Test
    public void refusesInvalidSinkRunsAndOutputCountsBeforeResuming() {
        NBTTagCompound tag = encode(processing(1).createSnapshot());
        NBTTagCompound external = pattern(tag).getCompoundTag("External");
        NBTTagList queue = external.getTagList("Pending", NBT.TAG_COMPOUND);
        NBTTagCompound run = new NBTTagCompound();
        run.setLong("Most", 1);
        run.setLong("Least", 2);
        run.setInteger("Count", Integer.MAX_VALUE);
        queue.appendTag(run);
        assertThrows(IllegalArgumentException.class, () -> decode(tag));
        queue.removeTag(0);
        NBTTagList expected = external.getTagList("Expected", NBT.TAG_COMPOUND);
        NBTTagCompound output = (NBTTagCompound) expected.removeTag(0);
        assertThrows(IllegalArgumentException.class, () -> decode(tag));
        expected.appendTag(output);
        external.removeTag("Pending");
        assertThrows(IllegalArgumentException.class, () -> decode(tag));
    }

    @Test
    public void refusesMissingResourcesUnknownVersionsAndWrongTagTypes() {
        NBTTagCompound tag = encode(processing(1).createSnapshot());
        assertEquals(
            2,
            tag.getTagList("Keys", NBT.TAG_COMPOUND)
                .tagCount());
        assertThrows(IllegalArgumentException.class, () -> RSTaskCodec.read(tag, ignored -> null));
        tag.setInteger("Version", 99);
        assertThrows(IllegalArgumentException.class, () -> decode(tag));
        NBTTagCompound malformed = encode(processing(1).createSnapshot());
        pattern(malformed).setInteger("External", 3);
        assertThrows(IllegalArgumentException.class, () -> decode(malformed));
        NBTTagCompound truncated = encode(processing(1).createSnapshot());
        truncated.setInteger("Amount", 1);
        assertThrows(IllegalArgumentException.class, () -> decode(truncated));
    }

    @Test
    public void invalidKeyReferencesAndDuplicateInventoryRowsAreRejected() {
        NBTTagCompound tag = encode(processing(1).createSnapshot());
        NBTTagList resources = tag.getTagList("Initial", NBT.TAG_COMPOUND);
        NBTTagCompound resource = resources.getCompoundTagAt(0);
        resources.appendTag(resource.copy());
        assertThrows(IllegalArgumentException.class, () -> decode(tag));
        resources.removeTag(1);
        resource.setInteger("Key", 99);
        assertThrows(IllegalArgumentException.class, () -> decode(tag));
    }

    @Test
    public void rejectsDuplicatePatternIdsAndOversizeKeyData() {
        NBTTagCompound tag = encode(processing(1).createSnapshot());
        NBTTagList patterns = tag.getTagList("Patterns", NBT.TAG_COMPOUND);
        patterns.appendTag(pattern(tag).copy());
        assertThrows(IllegalArgumentException.class, () -> decode(tag));
        NBTTagCompound tooLarge = encode(processing(1).createSnapshot());
        tooLarge.getTagList("Keys", NBT.TAG_COMPOUND)
            .getCompoundTagAt(0)
            .setByteArray("Data", new byte[RSTaskCodec.MAX_KEY_BYTES]);
        assertThrows(IllegalArgumentException.class, () -> decode(tooLarge));
    }
}
