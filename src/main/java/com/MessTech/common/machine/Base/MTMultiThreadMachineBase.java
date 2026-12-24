package com.MessTech.common.machine.Base;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.util.FluidEjectionHelper;
import gregtech.api.util.GTUtility;
import gregtech.api.util.GTWaila;
import gregtech.api.util.ItemEjectionHelper;
import gregtech.api.util.VoidProtectionHelper;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import lombok.Getter;
import lombok.Setter;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;
import mcp.mobius.waila.api.SpecialChars;
import mcp.mobius.waila.overlay.tooltiprenderers.TTRenderBar;
import mcp.mobius.waila.overlay.tooltiprenderers.TTRenderStack;

/**
 * Base class for tick-driven, multi-threaded parallel machines: the scheduler runs from {@code checkProcessing()},
 * normally once per second, so {@code startRecipeProcessing()} / {@code endRecipeProcessing()} are active while inputs
 * are read and consumed. Each {@link WorkThread} owns one recipe pool and runs several independent {@link RecipeTask}s
 * (one started recipe with its own progress, EU/t, parallel count and outputs).
 * <p>
 * Subclasses set {@code mMaxProgresstime} to a short cycle (e.g. 20 ticks) and call
 * {@link #tickThreadScheduler(IGregTechTileEntity, long)} from {@code checkProcessing()}.
 */
public abstract class MTMultiThreadMachineBase<T extends MTMultiThreadMachineBase<T>> extends MTMultiMachineBase<T> {

    /** Work-thread registry, ordered by creation time. */
    protected final Map<String, WorkThread> threads = new LinkedHashMap<>();

    private final Set<RecipeTask> settledTasks = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<Runnable> inputSettlementActions = new ArrayList<>();
    private boolean inputProcessing;
    private boolean inputSettlementFailed;
    private boolean stoppedDuringInputProcessing;
    private boolean lastInputSettlementSuccessful;
    private int schedulerStart;

    @Override
    public void startRecipeProcessing() {
        if (inputProcessing) throw new IllegalStateException("Nested recipe input processing window");
        settledTasks.clear();
        for (WorkThread thread : threads.values()) settledTasks.addAll(thread.getTasks());
        inputSettlementActions.clear();
        inputSettlementFailed = false;
        stoppedDuringInputProcessing = false;
        lastInputSettlementSuccessful = false;
        inputProcessing = true;
        super.startRecipeProcessing();
    }

    @Override
    public void setResultIfFailure(CheckRecipeResult result) {
        if (inputProcessing && !result.wasSuccessful()) inputSettlementFailed = true;
        super.setResultIfFailure(result);
    }

    @Override
    public void stopMachine(ShutDownReason reason) {
        if (inputProcessing) {
            inputSettlementFailed = true;
            stoppedDuringInputProcessing = true;
        }
        super.stopMachine(reason);
    }

    /** Includes programmable dual-hatch hooks injected into the superclass's end phase. */
    @Override
    public void endRecipeProcessing() {
        if (!inputProcessing) return;
        boolean completed = false;
        try {
            super.endRecipeProcessing();
            completed = true;
        } finally {
            lastInputSettlementSuccessful = completed && !inputSettlementFailed;
            inputProcessing = false;
            try {
                if (lastInputSettlementSuccessful) {
                    for (Runnable action : inputSettlementActions) action.run();
                } else {
                    // A hatch may already have extracted part of the input. Never invent a refund or retain
                    // outputs for a new task whose full input payment cannot be established.
                    for (WorkThread thread : threads.values()) {
                        thread.getTasks()
                            .removeIf(task -> !settledTasks.contains(task));
                    }
                    if (!stoppedDuringInputProcessing && getBaseMetaTileEntity() != null) {
                        stopMachine(ShutDownReasonRegistry.CRITICAL_NONE);
                    }
                }
            } finally {
                settledTasks.clear();
                inputSettlementActions.clear();
            }
        }
    }

    /** Publish input-dependent state only after every participating hatch has settled successfully. */
    protected void afterInputSettlement(Runnable action) {
        if (!inputProcessing) throw new IllegalStateException("No recipe input processing window");
        inputSettlementActions.add(action);
    }

    protected boolean wasLastInputSettlementSuccessful() {
        return lastInputSettlementSuccessful;
    }

    public MTMultiThreadMachineBase(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public MTMultiThreadMachineBase(String aName) {
        super(aName);
    }

    // region Thread management API

    /** Maximum number of work threads. */
    public abstract int getMaxThreadCount();

    /** Main scheduler interval in ticks. Defaults to 20 ticks = 1 second. */
    protected int getMainThreadInterval() {
        return 20;
    }

    /** New recipe tasks one thread may start per scheduler tick. */
    protected int getMaxNewTasksPerThread(WorkThread thread) {
        return 16;
    }

    /** Maximum parallel recipe copies per single task. */
    protected int getMaxParallelForTask(RecipeTask task) {
        return 1;
    }

    /** Maximum parallel recipe copies a thread may request before a task exists. */
    protected int getMaxParallelForThread(WorkThread thread) {
        return 1;
    }

    /** Default thread name generator. */
    protected String getDefaultThreadName(int index) {
        return "Thread_" + index;
    }

    public Collection<WorkThread> getThreads() {
        return threads.values();
    }

    public List<String> getThreadNames() {
        return new ArrayList<>(threads.keySet());
    }

    public int getThreadCount() {
        return threads.size();
    }

    @Nullable
    public WorkThread getThread(String name) {
        return name == null ? null : threads.get(name);
    }

    @Nullable
    public WorkThread addThread(String name) {
        if (name == null || name.isEmpty()) return null;
        if (threads.containsKey(name)) return null;
        if (threads.size() >= getMaxThreadCount()) return null;

        WorkThread thread = new WorkThread(name);
        threads.put(name, thread);
        onThreadAdded(thread);
        return thread;
    }

    public boolean removeThread(String name) {
        WorkThread removed = threads.remove(name);
        if (removed != null) {
            onThreadRemoved(removed);
            return true;
        }
        return false;
    }

    public void clearThreads() {
        for (WorkThread thread : new ArrayList<>(threads.values())) {
            removeThread(thread.getName());
        }
    }

    protected void onThreadAdded(WorkThread thread) {}

    protected void onThreadRemoved(WorkThread thread) {}

    /** Scheduling priority: higher priority threads get first chance to consume power/inputs. */
    protected int getThreadPriority(WorkThread thread) {
        return 0;
    }

    // endregion

    // region NBT persistence

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);

        NBTTagList taskList = new NBTTagList();
        for (WorkThread thread : threads.values()) {
            for (RecipeTask task : thread.getTasks()) {
                NBTTagCompound entry = new NBTTagCompound();
                entry.setString("thread", thread.getName());
                entry.setInteger("progress", task.progressTime);
                entry.setInteger("max", task.maxProgressTime);
                entry.setLong("eut", task.eut);
                entry.setInteger("parallel", task.parallel);
                entry.setBoolean("awaitingOutput", task.awaitingOutput);
                if (task.inputColors != null) entry.setByteArray("inputColors", task.inputColors);

                if (task.outputItems != null) {
                    entry.setInteger("itemOutCount", task.outputItems.length);
                    for (int i = 0; i < task.outputItems.length; i++) {
                        if (task.outputItems[i] != null) {
                            GTUtility.saveItem(entry, "itemOut" + i, task.outputItems[i]);
                        }
                    }
                }
                if (task.outputFluids != null) {
                    entry.setInteger("fluidOutCount", task.outputFluids.length);
                    for (int i = 0; i < task.outputFluids.length; i++) {
                        if (task.outputFluids[i] != null) {
                            entry.setTag("fluidOut" + i, task.outputFluids[i].writeToNBT(new NBTTagCompound()));
                        }
                    }
                }

                writeTaskData(thread, task, entry);
                taskList.appendTag(entry);
            }
        }
        aNBT.setTag("nsfTasks", taskList);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        clearAllTasks();

        if (!aNBT.hasKey("nsfTasks")) return;
        NBTTagList taskList = aNBT.getTagList("nsfTasks", 10);
        for (int i = 0; i < taskList.tagCount(); i++) {
            NBTTagCompound entry = taskList.getCompoundTagAt(i);
            WorkThread thread = getThread(entry.getString("thread"));
            if (thread == null || thread.getRecipeMap() == null) continue;

            ItemStack[] itemOutputs = null;
            if (entry.hasKey("itemOutCount")) {
                int count = entry.getInteger("itemOutCount");
                itemOutputs = new ItemStack[count];
                for (int j = 0; j < count; j++) {
                    itemOutputs[j] = GTUtility.loadItem(entry, "itemOut" + j);
                }
            }

            FluidStack[] fluidOutputs = null;
            if (entry.hasKey("fluidOutCount")) {
                int count = entry.getInteger("fluidOutCount");
                fluidOutputs = new FluidStack[count];
                for (int j = 0; j < count; j++) {
                    if (entry.hasKey("fluidOut" + j)) {
                        fluidOutputs[j] = FluidStack.loadFluidStackFromNBT(entry.getCompoundTag("fluidOut" + j));
                    }
                }
            }

            RecipeTask task = thread.start(entry.getInteger("max"), thread.getRecipeMap(), itemOutputs, fluidOutputs);
            task.progressTime = Math.max(0, Math.min(task.maxProgressTime, entry.getInteger("progress")));
            task.eut = Math.max(0, entry.getLong("eut"));
            task.parallel = Math.max(1, entry.getInteger("parallel"));
            task.awaitingOutput = entry.getBoolean("awaitingOutput");
            if (entry.hasKey("inputColors")) task.inputColors = entry.getByteArray("inputColors");
            readTaskData(thread, task, entry);
        }
    }

    protected void writeTaskData(WorkThread thread, RecipeTask task, NBTTagCompound entry) {}

    protected void readTaskData(WorkThread thread, RecipeTask task, NBTTagCompound entry) {}

    // endregion

    // region Waila

    private static final int WAILA_COMPACT_THREADS = 6;
    private static final int WAILA_OUTPUT_PREVIEW = 3;

    /** Override for machine modes that process a normal recipe on the controller instead of work threads. */
    protected boolean usesThreadedProcessing() {
        return true;
    }

    protected String getWailaThreadName(String name) {
        return name;
    }

    /** GUI and Waila can show exact work units independently of the scheduler's paid tick counter. */
    protected long getDisplayedProgress(RecipeTask task) {
        return Math.max(0, Math.min(task.getMaxProgressTime(), task.getProgressTime()));
    }

    protected long getDisplayedProgressLimit(RecipeTask task) {
        return task.getMaxProgressTime();
    }

    /** Expanded progress label, formatted on the client from the server's thread snapshot. */
    protected String formatWailaThreadProgress(NBTTagCompound entry) {
        return StatCollector.translateToLocalFormatted(
            entry.getInteger("tasks") > 1 ? "machine.multithread.waila.work" : "machine.multithread.waila.time",
            String.format(Locale.ROOT, "%.1f", entry.getLong("progress") / 20.0),
            String.format(Locale.ROOT, "%.1f", entry.getLong("duration") / 20.0));
    }

    /** Machine-specific details are sent only when the player expands the tooltip. */
    protected void writeWailaThreadDetails(WorkThread thread, NBTTagCompound entry) {}

    protected void addWailaThreadDetails(NBTTagCompound entry, List<String> currentTip) {}

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        if (!usesThreadedProcessing()) return;

        NBTTagCompound data = new NBTTagCompound();
        boolean expanded = player.isSneaking();
        data.setBoolean("expanded", expanded);
        data.setInteger("capacity", getMaxThreadCount());
        NBTTagList list = new NBTTagList();
        int index = 0;
        int occupied = 0;
        long tasks = 0;
        for (WorkThread thread : threads.values()) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setString("name", thread.getName());
            entry.setInteger("index", ++index);
            entry.setInteger(
                "tasks",
                thread.getTasks()
                    .size());
            if (thread.isActive()) occupied++;
            tasks += thread.getTasks()
                .size();
            long progress = 0;
            long duration = 0;
            long parallel = 0;
            int blocked = 0;
            for (RecipeTask task : thread.getTasks()) {
                progress += getDisplayedProgress(task);
                duration += getDisplayedProgressLimit(task);
                parallel += task.getParallel();
                if (task.isAwaitingOutput()) blocked++;
            }
            entry.setLong("progress", progress);
            entry.setLong("duration", duration);
            entry.setLong("parallel", parallel);
            entry.setLong("eut", thread.getEUt());
            entry.setInteger("blocked", blocked);
            if (expanded) {
                writeWailaOutputs(thread, entry);
                writeWailaThreadDetails(thread, entry);
            }
            list.appendTag(entry);
        }
        data.setInteger("occupied", occupied);
        data.setLong("tasks", tasks);
        data.setTag("list", list);
        tag.setTag("mtThreads", data);
    }

    private void writeWailaOutputs(WorkThread thread, NBTTagCompound entry) {
        NBTTagList outputs = new NBTTagList();
        int count = 0;
        for (RecipeTask task : thread.getTasks()) {
            if (task.getOutputItems() != null) {
                for (ItemStack stack : task.getOutputItems()) {
                    if (stack == null || stack.stackSize <= 0) continue;
                    count++;
                    if (outputs.tagCount() >= WAILA_OUTPUT_PREVIEW) continue;
                    NBTTagCompound output = new NBTTagCompound();
                    ItemStack display = stack.copy();
                    display.stackSize = 1;
                    output.setTag("item", display.writeToNBT(new NBTTagCompound()));
                    output.setInteger("amount", stack.stackSize);
                    output.setString("icon", TTRenderStack.create(display, true));
                    outputs.appendTag(output);
                }
            }
            if (task.getOutputFluids() != null) {
                for (FluidStack stack : task.getOutputFluids()) {
                    if (stack == null || stack.amount <= 0) continue;
                    count++;
                    if (outputs.tagCount() >= WAILA_OUTPUT_PREVIEW) continue;
                    NBTTagCompound output = new NBTTagCompound();
                    output.setString(
                        "fluid",
                        stack.getFluid()
                            .getName());
                    output.setInteger("amount", stack.amount);
                    output.setString("icon", TTRenderStack.create(GTUtility.getFluidDisplayStack(stack, false), true));
                    outputs.appendTag(output);
                }
            }
        }
        entry.setTag("outputs", outputs);
        entry.setInteger("outputCount", count);
    }

    @Override
    public void getExtraWailaBody(ItemStack itemStack, List<String> currentTip, NBTTagCompound tag,
        IWailaDataAccessor accessor, IWailaConfigHandler config) {
        super.getExtraWailaBody(itemStack, currentTip, tag, accessor, config);
        if (!tag.hasKey("mtThreads") || tag.getBoolean("incompleteStructure")) return;

        // Replace GT's scheduler-cycle row with recipe progress. Keep its maintenance, power, mode and error lines.
        if (showRecipeTextInGUI()) {
            currentTip.remove(
                GTWaila.getMachineProgressString(
                    tag.getBoolean("isActive"),
                    tag.getBoolean("isAllowedToWork"),
                    tag.getInteger("maxProgress"),
                    tag.getInteger("progress")));
        }
        NBTTagCompound data = tag.getCompoundTag("mtThreads");
        boolean expanded = data.getBoolean("expanded");
        boolean running = tag.getBoolean("isActive") && tag.getBoolean("isAllowedToWork");
        currentTip.add(
            StatCollector.translateToLocalFormatted(
                "machine.multithread.waila.threads",
                formatNumber(data.getInteger("occupied")),
                formatNumber(data.getInteger("capacity"))) + SpecialChars.TAB
                + StatCollector
                    .translateToLocalFormatted("machine.multithread.waila.tasks", formatNumber(data.getLong("tasks"))));

        NBTTagList list = data.getTagList("list", 10);
        int shown = 0;
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            int taskCount = entry.getInteger("tasks");
            if (!expanded && (taskCount == 0 || shown >= WAILA_COMPACT_THREADS)) continue;
            shown++;
            String state;
            if (taskCount == 0) {
                state = StatCollector.translateToLocal("machine.multithread.waila.idle");
            } else if (!running) {
                state = StatCollector.translateToLocal("machine.multithread.waila.paused");
            } else if (entry.getInteger("blocked") > 0) {
                state = StatCollector.translateToLocalFormatted(
                    "machine.multithread.waila.blocked",
                    entry.getInteger("blocked"),
                    taskCount);
            } else {
                state = StatCollector.translateToLocal("machine.multithread.waila.running");
            }
            currentTip.add(
                StatCollector.translateToLocalFormatted(
                    "machine.multithread.waila.thread",
                    entry.getInteger("index"),
                    getWailaThreadName(entry.getString("name"))) + SpecialChars.TAB + state);
            if (taskCount > 0) {
                long duration = entry.getLong("duration");
                double ratio = duration > 0 ? Math.min(1.0, (double) entry.getLong("progress") / duration) : 0;
                String progress = expanded ? formatWailaThreadProgress(entry)
                    : StatCollector.translateToLocalFormatted(
                        "machine.multithread.waila.progress",
                        String.format(Locale.ROOT, duration >= 1200 ? "%.1f" : "%.0f", ratio * 100));
                int topColor = 0xFF47BFC4;
                int bottomColor = 0xFF237880;
                if (!running) {
                    topColor = 0xFF707780;
                    bottomColor = 0xFF454B55;
                } else if (entry.getInteger("blocked") > 0) {
                    topColor = 0xFFE9AD42;
                    bottomColor = 0xFF996023;
                }
                currentTip.add(TTRenderBar.create(progress, topColor, bottomColor, ratio));
                if (expanded) {
                    currentTip.add(
                        StatCollector.translateToLocalFormatted(
                            "machine.multithread.waila.parallel",
                            formatNumber(entry.getLong("parallel")),
                            formatNumber(taskCount))
                            + SpecialChars.TAB
                            + StatCollector.translateToLocalFormatted(
                                "machine.multithread.waila.energy",
                                formatNumber(running ? entry.getLong("eut") : 0)));
                    addWailaOutputs(entry, currentTip);
                }
            }
            if (expanded) addWailaThreadDetails(entry, currentTip);
        }
        if (!expanded) {
            int hidden = data.getInteger("occupied") - shown;
            if (hidden > 0) {
                currentTip.add(StatCollector.translateToLocalFormatted("machine.multithread.waila.more", hidden));
            }
            if (data.getInteger("occupied") == 0) {
                currentTip.add(
                    StatCollector.translateToLocal(
                        tag.getBoolean("isAllowedToWork") ? "machine.multithread.waila.idle"
                            : "machine.multithread.waila.paused"));
            }
            currentTip.add(StatCollector.translateToLocal("machine.multithread.waila.expand"));
        }
    }

    private void addWailaOutputs(NBTTagCompound entry, List<String> currentTip) {
        NBTTagList outputs = entry.getTagList("outputs", 10);
        if (outputs.tagCount() == 0) return;
        currentTip.add(StatCollector.translateToLocal("machine.multithread.waila.outputs"));
        for (int i = 0; i < outputs.tagCount(); i++) {
            NBTTagCompound output = outputs.getCompoundTagAt(i);
            String name;
            boolean fluid = output.hasKey("fluid");
            if (fluid) {
                String fluidName = output.getString("fluid");
                name = FluidRegistry.getFluid(fluidName) == null ? fluidName
                    : new FluidStack(FluidRegistry.getFluid(fluidName), 1).getLocalizedName();
            } else {
                ItemStack stack = ItemStack.loadItemStackFromNBT(output.getCompoundTag("item"));
                if (stack == null) continue;
                name = stack.getDisplayName();
            }
            currentTip.add(
                "  " + output.getString("icon")
                    + GTWaila.getStackListLine(name, output.getInteger("amount"))
                    + (fluid ? " L" : ""));
        }
        int remaining = entry.getInteger("outputCount") - outputs.tagCount();
        if (remaining > 0) {
            currentTip
                .add(StatCollector.translateToLocalFormatted("GT5U.waila.producing.andmore", formatNumber(remaining)));
        }
    }

    // endregion

    // region GUI status text

    public WorkThread getThreadByIndex(int index) {
        if (index < 0) return null;
        int current = 0;
        for (WorkThread thread : threads.values()) {
            if (current == index) return thread;
            current++;
        }
        return null;
    }

    public String getThreadName(int index) {
        WorkThread thread = getThreadByIndex(index);
        return thread == null ? "" : thread.getName();
    }

    public boolean isThreadActive(int index) {
        WorkThread thread = getThreadByIndex(index);
        return thread != null && thread.isActive();
    }

    public double getThreadProgress(int index) {
        WorkThread thread = getThreadByIndex(index);
        if (thread == null || !thread.isActive()) return 0;
        RecipeTask task = thread.getTasks()
            .get(0);
        long max = getDisplayedProgressLimit(task);
        if (max <= 0) return 0;
        return Math.min(1.0, (double) getDisplayedProgress(task) / max);
    }

    /** Builds a simple text representation of all threads, used by the base multi-thread GUI. */
    public String getThreadStatusText() {
        StringBuilder sb = new StringBuilder();
        for (WorkThread thread : threads.values()) {
            sb.append(thread.getName())
                .append(": ");
            if (!thread.isActive()) {
                sb.append("idle\n");
                continue;
            }
            for (RecipeTask task : thread.getTasks()) {
                sb.append(task.getProgressTime())
                    .append('/')
                    .append(task.getMaxProgressTime())
                    .append("t ")
                    .append(task.getParallel())
                    .append("x ")
                    .append(task.getEUt())
                    .append("EU/t  ");
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    // endregion

    // region Scheduler

    /** Advances recipe progress only after GT successfully supplies this tick's power. */
    @Override
    public boolean onRunningTick(ItemStack stack) {
        if (!usesThreadedProcessing()) return super.onRunningTick(stack);
        IGregTechTileEntity base = getBaseMetaTileEntity();
        lEUt = -getTotalThreadEUt();
        if (base == null || !base.isAllowedToWork()) {
            lEUt = 0;
            return true;
        }
        if (!super.onRunningTick(stack)) return false;
        beforePaidTaskProgress();
        for (WorkThread thread : threads.values()) {
            for (RecipeTask task : thread.getTasks()) {
                if (task.awaitingOutput || task.progressTime >= task.maxProgressTime) continue;
                if (!onTaskTick(thread, task)) return false;
                task.progressTime = nextTaskProgress(thread, task);
            }
        }
        return true;
    }

    /** Allocate shared inputs once, after a successful energy draw and before computing any worker's progress. */
    protected void beforePaidTaskProgress() {}

    /** Most workers advance one tick. Beam crafting instead measures the particles supplied after paying EU. */
    protected int nextTaskProgress(WorkThread thread, RecipeTask task) {
        return task.progressTime + 1;
    }

    /** Finishes and starts tasks inside GT's recipe-processing window. */
    protected void tickThreadScheduler(IGregTechTileEntity base, long aTick) {
        List<WorkThread> orderedThreads = new ArrayList<>(threads.values());
        // Give equal-priority pools a turn at the remaining input/power budget instead of always starting #1 first.
        if (!orderedThreads.isEmpty()) {
            Collections.rotate(orderedThreads, -schedulerStart);
            schedulerStart = (schedulerStart + 1) % orderedThreads.size();
        }
        orderedThreads.sort(
            Comparator.comparingInt(this::getThreadPriority)
                .reversed());
        for (WorkThread thread : orderedThreads) {
            tickThread(base, thread, aTick);
        }
    }

    protected void tickThread(IGregTechTileEntity base, WorkThread thread, long aTick) {
        // Progress is advanced by onRunningTick, after power and auxiliary resources are supplied.
        Iterator<RecipeTask> iterator = thread.getTasks()
            .iterator();
        while (iterator.hasNext()) {
            RecipeTask task = iterator.next();
            if (task.progressTime >= task.maxProgressTime) {
                if (canOutputTask(task) && finishTask(thread, task)) {
                    iterator.remove();
                } else {
                    task.setAwaitingOutput(true);
                }
            }
        }

        // Start more independent tasks from the same thread/pool
        int attempts = 0;
        while (attempts < getMaxNewTasksPerThread(thread)) {
            CheckRecipeResult result = checkAndStartThread(base, thread);
            if (!result.wasSuccessful()) break;
            attempts++;
        }
    }

    /** Whether every output of the task currently fits into the output buses/hatches; avoids voiding outputs. */
    protected boolean canOutputTask(RecipeTask task) {
        if (task.outputItems == null && task.outputFluids == null) return true;
        if ((task.outputItems == null || task.outputItems.length == 0)
            && (task.outputFluids == null || task.outputFluids.length == 0)) {
            return true;
        }

        VoidProtectionHelper helper = new VoidProtectionHelper().setMachine(this, true, true)
            .setItemOutputs(task.outputItems)
            .setFluidOutputs(task.outputFluids)
            .build();
        return helper.getMaxParallel() > 0;
    }

    /**
     * Try to start one recipe task on the given work thread.
     *
     * @return successful result if a task was started.
     */
    @NotNull
    protected CheckRecipeResult checkAndStartThread(IGregTechTileEntity base, WorkThread thread) {
        return CheckRecipeResultRegistry.NO_RECIPE;
    }

    protected boolean finishTask(WorkThread thread, RecipeTask task) {
        ItemEjectionHelper items = new ItemEjectionHelper(getOutputBusses(), true);
        FluidEjectionHelper fluids = new FluidEjectionHelper(getOutputHatches(task.outputFluids), true);
        if (task.outputItems != null && task.outputItems.length > 0
            && items.ejectItems(Arrays.asList(task.outputItems), 1) != 1) return false;
        if (task.outputFluids != null && task.outputFluids.length > 0
            && fluids.ejectFluids(Arrays.asList(task.outputFluids), 1) != 1) return false;
        items.commit();
        fluids.commit();
        onTaskFinished(thread, task);
        return true;
    }

    protected void onTaskStarted(WorkThread thread, RecipeTask task) {}

    protected void onTaskFinished(WorkThread thread, RecipeTask task) {}

    /** Supplies auxiliary resources before one paid tick advances. A failed hook must stop the machine. */
    protected boolean onTaskTick(WorkThread thread, RecipeTask task) {
        return true;
    }

    protected long getTotalThreadEUt() {
        long total = 0;
        for (WorkThread thread : threads.values()) {
            long eut = thread.getEUt();
            total = eut > Long.MAX_VALUE - total ? Long.MAX_VALUE : total + eut;
        }
        return total;
    }

    protected void clearAllTasks() {
        for (WorkThread thread : threads.values()) {
            thread.clearTasks();
        }
    }

    // endregion

    /** A named worker bound to one recipe pool, holding multiple {@link RecipeTask}s. */
    @Getter
    public class WorkThread {

        private final String name;
        private RecipeMap<?> recipeMap;
        private int circuitNumber = 0;
        private final List<RecipeTask> tasks = new ArrayList<>();

        public WorkThread(String name) {
            this.name = name;
        }

        public WorkThread setRecipeMap(RecipeMap<?> recipeMap) {
            this.recipeMap = recipeMap;
            return this;
        }

        public WorkThread setCircuitNumber(int circuitNumber) {
            this.circuitNumber = circuitNumber;
            return this;
        }

        public boolean isActive() {
            return !tasks.isEmpty();
        }

        /** Aggregate EU/t of all running (not output-blocked) tasks in this thread. */
        public long getEUt() {
            long total = 0;
            for (RecipeTask task : tasks) {
                if (!task.isAwaitingOutput() && task.progressTime < task.maxProgressTime) {
                    total = task.eut > Long.MAX_VALUE - total ? Long.MAX_VALUE : total + task.eut;
                }
            }
            return total;
        }

        /** Aggregate parallel count of all tasks in this thread. */
        public int getParallel() {
            int total = 0;
            for (RecipeTask task : tasks) {
                total += task.parallel;
            }
            return total;
        }

        // Single-progress view used by the GUI: first task, or 0 when idle.
        public int getProgressTime() {
            return tasks.isEmpty() ? 0 : tasks.get(0).progressTime;
        }

        public int getMaxProgressTime() {
            return tasks.isEmpty() ? 0 : tasks.get(0).maxProgressTime;
        }

        public ItemStack[] getOutputItems() {
            return tasks.isEmpty() ? null : tasks.get(0).outputItems;
        }

        public FluidStack[] getOutputFluids() {
            return tasks.isEmpty() ? null : tasks.get(0).outputFluids;
        }

        public void clearTasks() {
            tasks.clear();
        }

        /** Legacy helper: add a single task (one task per thread). */
        public RecipeTask start(int duration, RecipeMap<?> map, ItemStack[] outputs, FluidStack[] fluidOutputs) {
            RecipeTask task = new RecipeTask(duration, map, outputs, fluidOutputs);
            tasks.add(task);
            onTaskStarted(this, task);
            return task;
        }
    }

    /** A single independent started recipe inside a thread. */
    public class RecipeTask {

        @Getter
        private final RecipeMap<?> recipeMap;
        @Getter
        private int progressTime = 0;
        @Getter
        private final int maxProgressTime;
        private long eut = 0;
        @Getter
        private int parallel = 1;
        @Setter
        @Getter
        private boolean awaitingOutput = false;
        @Setter
        @Getter
        private Object moduleData = null;
        /** Original source colors, retained when a programmable buffer becomes empty after consuming its items. */
        @Getter
        @Setter
        private byte[] inputColors;
        @Getter
        private ItemStack[] outputItems;
        @Getter
        private FluidStack[] outputFluids;

        public RecipeTask(int duration, RecipeMap<?> recipeMap, ItemStack[] outputItems, FluidStack[] outputFluids) {
            this.maxProgressTime = Math.max(1, duration);
            this.recipeMap = recipeMap;
            this.outputItems = outputItems;
            this.outputFluids = outputFluids;
        }

        public long getEUt() {
            return eut;
        }

        public void setEUt(long eut) {
            this.eut = eut;
        }

        public void setParallel(int parallel) {
            this.parallel = Math.max(1, parallel);
        }

    }
}
