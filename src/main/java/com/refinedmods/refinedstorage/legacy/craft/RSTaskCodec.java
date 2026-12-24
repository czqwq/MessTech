package com.refinedmods.refinedstorage.legacy.craft;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import com.google.common.io.ByteStreams;
import com.refinedmods.refinedstorage.api.autocrafting.Ingredient;
import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.autocrafting.PatternLayout;
import com.refinedmods.refinedstorage.api.autocrafting.PatternType;
import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSink;
import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSinkId;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskId;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskSnapshot;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskSnapshot.ExternalPatternSnapshot;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskSnapshot.InternalPatternSnapshot;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskSnapshot.PatternSnapshot;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskState;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceList;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceListImpl;
import com.refinedmods.refinedstorage.api.resource.list.ResourceList;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.craft.RSCrafting.CraftLocation;
import com.refinedmods.refinedstorage.legacy.craft.patterns.PatternData;

/**
 * Forge equivalent of TaskSnapshotCodecs. Each resource (including its NBT) appears once per task. The two
 * ordered maps of remaining inputs determine which alternatives the next crafting iteration will consume.
 * Decoding is all-or-nothing so the caller can keep a failed snapshot intact for recovery.
 */
public final class RSTaskCodec {

    static final int MAX_PATTERNS = 1024;
    static final int MAX_KEYS = 32768;
    static final int MAX_PENDING = 65536;
    static final int MAX_KEY_BYTES = 8 * 1024 * 1024;
    private static final int MAX_SLOTS = PatternData.PROCESSING_SLOTS;
    private static final int MAX_ALTERNATIVES = PatternData.MAX_CHOICES;
    private static final int VERSION = 1;

    private final Map<ResourceKey, Integer> indices = new LinkedHashMap<>();
    private final List<ResourceKey> keys = new ArrayList<>();
    private final Set<UUID> patternIds = new HashSet<>();
    private final DataOutputStream keyBytes = new DataOutputStream(ByteStreams.nullOutputStream());
    private int pending;

    private RSTaskCodec() {}

    public static NBTTagCompound write(TaskSnapshot task) {
        return write(task, key -> {
            if (!(key instanceof RSKey resource)) throw invalid("resource type");
            return resource.write();
        });
    }

    public static TaskSnapshot read(NBTTagCompound tag) {
        return read(tag, RSKey::read);
    }

    /** Inspect only task and sink ids when a machine reloads before its task owner. */
    static boolean pending(NBTTagList jobs, TaskId task, ExternalPatternSinkId sink) {
        for (int i = 0; i < jobs.tagCount(); ++i) {
            NBTTagCompound tag = jobs.getCompoundTagAt(i)
                .getCompoundTag("Task");
            if (!matches(tag, task.id())) continue;
            if (tag.getBoolean("Cancelled") || !TaskState.RUNNING.name()
                .equals(tag.getString("State"))) return false;
            NBTTagList patterns = tag.getTagList("Patterns", NBT.TAG_COMPOUND);
            for (int j = 0; j < patterns.tagCount(); ++j) {
                NBTTagCompound pattern = patterns.getCompoundTagAt(j);
                if (!pattern.hasKey("External", NBT.TAG_COMPOUND)) continue;
                NBTTagList sinks = pattern.getCompoundTag("External")
                    .getTagList("Pending", NBT.TAG_COMPOUND);
                for (int k = 0; k < sinks.tagCount(); ++k) {
                    if (matches(sinks.getCompoundTagAt(k), sink.id())) return true;
                }
            }
            return false;
        }
        return false;
    }

    private static boolean matches(NBTTagCompound tag, UUID id) {
        return tag.getLong("Most") == id.getMostSignificantBits()
            && tag.getLong("Least") == id.getLeastSignificantBits();
    }

    static NBTTagCompound write(TaskSnapshot task, Function<ResourceKey, NBTTagCompound> encodeKey) {
        if (task == null || task.amount() <= 0
            || task.patterns()
                .size()
                > MAX_PATTERNS - task.completedPatterns()
                    .size()) {
            throw invalid("task");
        }
        RSTaskCodec codec = new RSTaskCodec();
        NBTTagCompound out = uuid(
            task.id()
                .id());
        out.setInteger("Version", VERSION);
        out.setInteger("Resource", codec.index(task.resource()));
        out.setLong("Amount", task.amount());
        if (task.actor() != Actor.EMPTY) out.setString(
            "Actor",
            actorName(
                task.actor()
                    .getName()));
        out.setBoolean("Notify", task.notifyActor());
        out.setLong("Started", task.startTime());
        out.setString(
            "State",
            task.state()
                .name());
        out.setBoolean("Cancelled", task.cancelled());
        NBTTagList active = new NBTTagList();
        task.patterns()
            .forEach((pattern, step) -> {
                if (!pattern.equals(step.pattern())) throw invalid("pattern key");
                active.appendTag(codec.writePattern(step, false));
            });
        out.setTag("Patterns", active);
        NBTTagList completed = new NBTTagList();
        for (PatternSnapshot step : task.completedPatterns()) completed.appendTag(codec.writePattern(step, true));
        out.setTag("Completed", completed);
        out.setTag(
            "Initial",
            codec.writeAmounts(
                task.initialRequirements()
                    .copyState()));
        out.setTag(
            "Stored",
            codec.writeAmounts(
                task.internalStorage()
                    .copyState()));
        NBTTagList table = new NBTTagList();
        for (ResourceKey key : codec.indices.keySet()) table.appendTag(codec.checkedKey(encodeKey.apply(key)));
        out.setTag("Keys", table);
        return out;
    }

    static TaskSnapshot read(NBTTagCompound tag, Function<NBTTagCompound, ResourceKey> decodeKey) {
        if (tag == null || integer(tag, "Version") != VERSION) throw invalid("version");
        RSTaskCodec codec = new RSTaskCodec();
        NBTTagList table = list(tag, "Keys", MAX_KEYS);
        for (int i = 0; i < table.tagCount(); ++i) {
            ResourceKey key = decodeKey.apply(codec.checkedKey(table.getCompoundTagAt(i)));
            if (key == null || codec.index(key) != i) throw invalid("unknown or duplicate resource");
            codec.keys.add(key);
        }
        long amount = number(tag, "Amount");
        if (amount <= 0) throw invalid("requested amount");
        String actor = tag.hasKey("Actor") ? actorName(string(tag, "Actor")) : null;
        Map<Pattern, PatternSnapshot> patterns = new LinkedHashMap<>();
        NBTTagList active = list(tag, "Patterns", MAX_PATTERNS);
        for (int i = 0; i < active.tagCount(); ++i) {
            PatternSnapshot step = codec.readPattern(active.getCompoundTagAt(i), false);
            patterns.put(step.pattern(), step);
        }
        List<PatternSnapshot> completed = new ArrayList<>();
        NBTTagList done = list(tag, "Completed", MAX_PATTERNS - active.tagCount());
        for (int i = 0; i < done.tagCount(); ++i) completed.add(codec.readPattern(done.getCompoundTagAt(i), true));
        TaskSnapshot snapshot = new TaskSnapshot(
            new TaskId(uuid(tag)),
            codec.key(integer(tag, "Resource")),
            amount,
            actor == null ? Actor.EMPTY : () -> actor,
            flag(tag, "Notify"),
            number(tag, "Started"),
            patterns,
            completed,
            codec.readResources(tag, "Initial", MAX_KEYS),
            codec.readResources(tag, "Stored", MAX_KEYS),
            TaskState.valueOf(string(tag, "State")),
            flag(tag, "Cancelled"));
        // A terminal task is removed immediately on the next tick. Never discard inventory on a broken state tag.
        if (snapshot.cancelled() && snapshot.state() != TaskState.RETURNING_INTERNAL_STORAGE
            && snapshot.state() != TaskState.COMPLETED) throw invalid("cancellation state");
        if (snapshot.state() == TaskState.COMPLETED && !snapshot.internalStorage()
            .isEmpty()) {
            throw invalid("completed inventory");
        }
        if (snapshot.state() == TaskState.RUNNING && !snapshot.initialRequirements()
            .isEmpty()) {
            throw invalid("initial extraction");
        }
        return snapshot;
    }

    private NBTTagCompound writePattern(PatternSnapshot step, boolean completed) {
        validate(step, completed);
        PatternLayout layout = step.pattern()
            .layout();
        NBTTagCompound tag = uuid(
            step.pattern()
                .id());
        tag.setBoolean("Root", step.root());
        NBTTagList ingredients = new NBTTagList();
        for (Ingredient ingredient : layout.ingredients()) {
            NBTTagCompound input = new NBTTagCompound();
            input.setLong("Amount", ingredient.amount());
            input.setIntArray(
                "Inputs",
                ingredient.inputs()
                    .stream()
                    .mapToInt(this::index)
                    .toArray());
            ingredients.appendTag(input);
        }
        tag.setTag("Ingredients", ingredients);
        tag.setTag("Outputs", writeAmounts(layout.outputs()));
        tag.setTag("Byproducts", writeAmounts(layout.byproducts()));
        NBTTagList allocations = new NBTTagList();
        step.ingredients()
            .forEach((slot, remaining) -> {
                NBTTagCompound allocation = new NBTTagCompound();
                allocation.setInteger("Slot", slot);
                NBTTagList choices = new NBTTagList();
                remaining.forEach((key, amount) -> choices.appendTag(writeAmount(key, amount)));
                allocation.setTag("Choices", choices);
                allocations.appendTag(allocation);
            });
        tag.setTag("Allocations", allocations);
        if (step.internalPattern() != null) {
            NBTTagCompound internal = new NBTTagCompound();
            internal.setLong(
                "Total",
                step.internalPattern()
                    .originalIterationsRemaining());
            internal.setLong(
                "Remaining",
                step.internalPattern()
                    .iterationsRemaining());
            tag.setTag("Internal", internal);
        } else {
            tag.setTag("External", writeExternal(step.externalPattern()));
        }
        return tag;
    }

    private PatternSnapshot readPattern(NBTTagCompound tag, boolean completed) {
        if (tag.hasKey("Internal") == tag.hasKey("External")) throw invalid("pattern type");
        List<Ingredient> ingredients = new ArrayList<>();
        NBTTagList slots = list(tag, "Ingredients", MAX_SLOTS);
        for (int i = 0; i < slots.tagCount(); ++i) {
            NBTTagCompound input = slots.getCompoundTagAt(i);
            require(input, "Inputs", NBT.TAG_INT_ARRAY);
            int[] ids = input.getIntArray("Inputs");
            if (ids.length > MAX_ALTERNATIVES) throw invalid("ingredient alternatives");
            List<ResourceKey> alternatives = new ArrayList<>(ids.length);
            for (int id : ids) alternatives.add(key(id));
            ingredients.add(new Ingredient(number(input, "Amount"), alternatives));
        }
        boolean internal = tag.hasKey("Internal");
        PatternLayout layout = new PatternLayout(
            ingredients,
            readAmounts(tag, "Outputs"),
            readAmounts(tag, "Byproducts"),
            internal ? PatternType.INTERNAL : PatternType.EXTERNAL);
        Map<Integer, Map<ResourceKey, Long>> allocations = new LinkedHashMap<>();
        NBTTagList entries = list(tag, "Allocations", slots.tagCount());
        for (int i = 0; i < entries.tagCount(); ++i) {
            NBTTagCompound entry = entries.getCompoundTagAt(i);
            Map<ResourceKey, Long> alternatives = new LinkedHashMap<>();
            NBTTagList choices = list(entry, "Choices", MAX_ALTERNATIVES);
            for (int j = 0; j < choices.tagCount(); ++j) {
                NBTTagCompound choice = choices.getCompoundTagAt(j);
                if (alternatives.put(key(integer(choice, "Key")), number(choice, "Amount")) != null) {
                    throw invalid("duplicate ingredient choice");
                }
            }
            if (allocations.put(integer(entry, "Slot"), alternatives) != null) throw invalid("duplicate slot");
        }
        String type = internal ? "Internal" : "External";
        require(tag, type, NBT.TAG_COMPOUND);
        NBTTagCompound state = tag.getCompoundTag(type);
        PatternSnapshot step = new PatternSnapshot(
            flag(tag, "Root"),
            new Pattern(uuid(tag), layout),
            allocations,
            internal ? new InternalPatternSnapshot(number(state, "Total"), number(state, "Remaining")) : null,
            internal ? null : readExternal(state));
        validate(step, completed);
        return step;
    }

    private NBTTagCompound writeExternal(ExternalPatternSnapshot state) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag(
            "Expected",
            writeAmounts(
                state.expectedOutputs()
                    .copyState()));
        tag.setTag(
            "Simulated",
            writeAmounts(
                state.simulatedIterationInputs()
                    .copyState()));
        tag.setLong("Total", state.originalIterationsToSendToSink());
        tag.setLong("Remaining", state.iterationsToSendToSink());
        tag.setLong("Received", state.iterationsReceived());
        tag.setBoolean("Intercepted", state.interceptedAnythingSinceLastStep());
        if (state.lastSinkResult() != null) tag.setString(
            "Result",
            state.lastSinkResult()
                .name());
        if (state.lastSinkDetails() instanceof CraftLocation location) {
            tag.setIntArray("Location", new int[] { location.dimension(), location.x(), location.y(), location.z() });
        }
        // The same machine often processes thousands of iterations. Preserve the FIFO order even across runs.
        NBTTagList queue = new NBTTagList();
        ExternalPatternSinkId previous = null;
        NBTTagCompound run = null;
        for (ExternalPatternSinkId sink : state.pendingSinkIds()) {
            if (!sink.equals(previous)) {
                run = uuid(sink.id());
                queue.appendTag(run);
                previous = sink;
            }
            run.setInteger("Count", run.getInteger("Count") + 1);
        }
        tag.setTag("Pending", queue);
        return tag;
    }

    private ExternalPatternSnapshot readExternal(NBTTagCompound tag) {
        Deque<ExternalPatternSinkId> queue = new ArrayDeque<>();
        NBTTagList runs = list(tag, "Pending", MAX_PENDING - pending);
        for (int i = 0; i < runs.tagCount(); ++i) {
            NBTTagCompound run = runs.getCompoundTagAt(i);
            int count = integer(run, "Count");
            if (count < 1 || count > MAX_PENDING - pending - queue.size()) throw invalid("pending iterations");
            ExternalPatternSinkId sink = new ExternalPatternSinkId(uuid(run));
            for (int j = 0; j < count; ++j) queue.addLast(sink);
        }
        CraftLocation location = null;
        if (tag.hasKey("Location")) {
            int[] coordinates = tag.getIntArray("Location");
            if (coordinates.length != 4) throw invalid("sink location");
            location = new CraftLocation(coordinates[0], coordinates[1], coordinates[2], coordinates[3]);
        }
        return new ExternalPatternSnapshot(
            readResources(tag, "Expected", MAX_SLOTS),
            readResources(tag, "Simulated", MAX_SLOTS * MAX_ALTERNATIVES),
            number(tag, "Total"),
            number(tag, "Remaining"),
            number(tag, "Received"),
            flag(tag, "Intercepted"),
            tag.hasKey("Result") ? ExternalPatternSink.Result.valueOf(string(tag, "Result")) : null,
            location,
            queue);
    }

    private void validate(PatternSnapshot step, boolean completed) {
        // A staged delivery references its pattern by UUID across both active and completed steps.
        if (!patternIds.add(
            step.pattern()
                .id()))
            throw invalid("duplicate pattern id");
        PatternLayout layout = step.pattern()
            .layout();
        boolean internal = layout.type() == PatternType.INTERNAL;
        if (layout.ingredients()
            .size() > MAX_SLOTS
            || layout.outputs()
                .size() > MAX_SLOTS
            || layout.byproducts()
                .size() > MAX_SLOTS
            || internal != (step.internalPattern() != null)
            || internal == (step.externalPattern() != null)) throw invalid("pattern layout");
        long total = internal ? step.internalPattern()
            .originalIterationsRemaining()
            : step.externalPattern()
                .originalIterationsToSendToSink();
        long remaining = internal ? step.internalPattern()
            .iterationsRemaining()
            : step.externalPattern()
                .iterationsToSendToSink();
        if (total <= 0 || remaining < 0
            || remaining > total
            || (completed && remaining != 0)
            || (!completed && internal && remaining == 0)) throw invalid("iterations");
        // A missing active allocation would let AbstractTaskPattern skip a required input entirely.
        if (remaining > 0 && step.ingredients()
            .size()
            != layout.ingredients()
                .size())
            throw invalid("missing slots");
        for (Ingredient ingredient : layout.ingredients()) {
            if (ingredient.inputs()
                .size() > MAX_ALTERNATIVES) throw invalid("ingredient alternatives");
        }
        for (Map.Entry<Integer, Map<ResourceKey, Long>> entry : step.ingredients()
            .entrySet()) {
            int slot = entry.getKey();
            if (slot < 0 || slot >= layout.ingredients()
                .size()) throw invalid("ingredient slot");
            Ingredient ingredient = layout.ingredients()
                .get(slot);
            if (remaining > Long.MAX_VALUE / ingredient.amount()) throw invalid("ingredient total");
            long required = remaining * ingredient.amount();
            for (Map.Entry<ResourceKey, Long> choice : entry.getValue()
                .entrySet()) {
                long amount = choice.getValue();
                if (amount < 0 || amount > required
                    || !ingredient.inputs()
                        .contains(choice.getKey())) {
                    throw invalid("ingredient allocation");
                }
                required -= amount;
            }
            if (required != 0) throw invalid("incomplete allocation");
        }
        if (!internal) validateExternal(step.externalPattern(), layout, completed);
    }

    private void validateExternal(ExternalPatternSnapshot state, PatternLayout layout, boolean completed) {
        long total = state.originalIterationsToSendToSink();
        long remaining = state.iterationsToSendToSink();
        long sent = total - remaining;
        int queued = state.pendingSinkIds()
            .size();
        // Refuse unknown extension data instead of silently discarding it.
        if (state.lastSinkDetails() != null && !(state.lastSinkDetails() instanceof CraftLocation)
            || queued > MAX_PENDING - pending
            || queued > sent
            || state.simulatedIterationInputs()
                .getAll()
                .size() > MAX_SLOTS * MAX_ALTERNATIVES) {
            throw invalid("processing state");
        }
        Map<ResourceKey, Long> outputs = new LinkedHashMap<>();
        for (ResourceAmount output : layout.outputs()) {
            long previous = outputs.getOrDefault(output.resource(), 0L);
            if (output.amount() > Long.MAX_VALUE / total - previous) throw invalid("output total");
            outputs.put(output.resource(), previous + output.amount());
        }
        if (!outputs.keySet()
            .containsAll(
                state.expectedOutputs()
                    .getAll()))
            throw invalid("unexpected output");
        long received = total;
        for (Map.Entry<ResourceKey, Long> output : outputs.entrySet()) {
            long perIteration = output.getValue();
            long expected = state.expectedOutputs()
                .get(output.getKey());
            if (expected < remaining * perIteration || expected > total * perIteration) throw invalid("output balance");
            received = Math.min(received, (total * perIteration - expected) / perIteration);
        }
        // A save between insertion and the next step can still have unreported sink releases in its queue.
        if (received != state.iterationsReceived() || queued < sent - received
            || (completed && (queued != 0 || received != total))) throw invalid("pending iterations");
        pending += queued;
    }

    private int index(ResourceKey key) {
        Integer existing = indices.get(key);
        if (existing != null) return existing;
        int next = indices.size();
        if (key == null || next >= MAX_KEYS) throw invalid("resource table");
        indices.put(key, next);
        return next;
    }

    // Account for arbitrary nested mod item NBT before copying keys into the task. Count bytes without
    // allocating a second serialized representation or compressing the table on every save.
    private NBTTagCompound checkedKey(NBTTagCompound tag) {
        if (tag == null) throw invalid("resource key");
        try {
            CompressedStreamTools.write(tag, keyBytes);
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid Refined Storage crafting resource", e);
        }
        if (keyBytes.size() > MAX_KEY_BYTES) throw invalid("resource table size");
        return tag;
    }

    private ResourceKey key(int index) {
        if (index < 0 || index >= keys.size()) throw invalid("resource reference");
        return keys.get(index);
    }

    private NBTTagCompound writeAmount(ResourceKey key, long amount) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Key", index(key));
        tag.setLong("Amount", amount);
        return tag;
    }

    private NBTTagList writeAmounts(Collection<ResourceAmount> amounts) {
        NBTTagList list = new NBTTagList();
        for (ResourceAmount amount : amounts) list.appendTag(writeAmount(amount.resource(), amount.amount()));
        return list;
    }

    private List<ResourceAmount> readAmounts(NBTTagCompound tag, String name) {
        NBTTagList list = list(tag, name, MAX_SLOTS);
        List<ResourceAmount> result = new ArrayList<>(list.tagCount());
        for (int i = 0; i < list.tagCount(); ++i) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            result.add(new ResourceAmount(key(integer(entry, "Key")), number(entry, "Amount")));
        }
        return result;
    }

    private ResourceList readResources(NBTTagCompound tag, String name, int maximum) {
        MutableResourceList resources = MutableResourceListImpl.orderPreserving();
        NBTTagList list = list(tag, name, maximum);
        for (int i = 0; i < list.tagCount(); ++i) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            ResourceKey key = key(integer(entry, "Key"));
            if (resources.contains(key)) throw invalid("duplicate " + name);
            resources.add(key, number(entry, "Amount"));
        }
        return resources;
    }

    private static NBTTagCompound uuid(UUID id) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setLong("Most", id.getMostSignificantBits());
        tag.setLong("Least", id.getLeastSignificantBits());
        return tag;
    }

    private static UUID uuid(NBTTagCompound tag) {
        return new UUID(number(tag, "Most"), number(tag, "Least"));
    }

    static NBTTagList list(NBTTagCompound tag, String name, int maximum) {
        require(tag, name, NBT.TAG_LIST);
        NBTTagList values = (NBTTagList) tag.getTag(name);
        if (values.tagCount() > maximum || (values.tagCount() > 0 && values.func_150303_d() != NBT.TAG_COMPOUND)) {
            throw invalid(name);
        }
        return values;
    }

    private static boolean flag(NBTTagCompound tag, String name) {
        require(tag, name, NBT.TAG_BYTE);
        byte value = tag.getByte(name);
        if (value != 0 && value != 1) throw invalid(name);
        return value == 1;
    }

    private static int integer(NBTTagCompound tag, String name) {
        require(tag, name, NBT.TAG_INT);
        return tag.getInteger(name);
    }

    private static long number(NBTTagCompound tag, String name) {
        require(tag, name, NBT.TAG_LONG);
        return tag.getLong(name);
    }

    private static String string(NBTTagCompound tag, String name) {
        require(tag, name, NBT.TAG_STRING);
        return tag.getString(name);
    }

    private static String actorName(String name) {
        if (name == null || name.length() > 1024) throw invalid("actor name");
        return name;
    }

    private static void require(NBTTagCompound tag, String name, int type) {
        if (!tag.hasKey(name, type)) throw invalid(name);
    }

    private static IllegalArgumentException invalid(String field) {
        return new IllegalArgumentException("Invalid Refined Storage crafting task field " + field);
    }
}
