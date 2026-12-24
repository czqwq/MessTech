package com.MessTech.common.machine;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_LHC;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_LHC_ACCELERATOR;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_LHC_ACCELERATOR_GLOW;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_LHC_COLLIDER;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_LHC_COLLIDER_GLOW;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.MessTech.common.gui.MTOmegaHadronColliderGui;
import com.MessTech.common.items.MTItems;
import com.MessTech.common.machine.omega.OmegaAccelerator;
import com.MessTech.common.machine.omega.OmegaCycle;
import com.MessTech.common.machine.omega.OmegaOutput;
import com.MessTech.common.machine.omega.OmegaParticleDemand;
import com.MessTech.common.machine.omega.OmegaStockingHatches;
import com.MessTech.common.machine.omega.OmegaTooltip;
import com.MessTech.common.network.OmegaFieldPacket;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.casing.Casings;
import gregtech.api.enums.SoundResource;
import gregtech.api.enums.Textures;
import gregtech.api.enums.TickTime;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.render.TextureFactory;
import gregtech.api.util.GTUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.api.util.shutdown.SimpleShutDownReason;
import gregtech.common.tileentities.machines.RecipeCheckReason;
import gregtech.loaders.postload.recipes.beamcrafter.BeamCrafterMetadata;
import gtnhlanth.common.beamline.BeamInformation;
import gtnhlanth.common.beamline.BeamLinePacket;
import gtnhlanth.common.hatch.MTEHatchInputBeamline;

@IMetaTileEntity.SkipGenerateDescription
public final class MTOmegaHadronCollider extends OmegaCraftingBase {

    public static final int THREADS = 4;
    public static final int MAX_PARALLEL = 4096;
    public static final int MAX_BUFFER = 2_000_000_000;
    private static final int ALL_LANES = 0xff;

    private final OmegaAccelerator accelerator = new OmegaAccelerator();
    private final OmegaFieldPacket.Sync fieldSync = new OmegaFieldPacket.Sync();
    private final OmegaParticleDemand[] demands = new OmegaParticleDemand[THREADS];
    private final int[] limits = new int[THREADS];
    private final List<WorkThread> workers = new ArrayList<>(THREADS);
    private long targetEV = 1_000_000_000L;
    private int targetCycles = 10;
    private int boostMode;
    private boolean beamEnabled = true;
    private boolean resetAfterCycle;
    private int autoMask = ALL_LANES;
    private String beamFailure = "";
    private byte clientFlags;
    private boolean ringWasRunning;

    public MTOmegaHadronCollider(int id, String name, String regional) {
        super(id, name, regional);
        initThreads();
    }

    private MTOmegaHadronCollider(String name) {
        super(name);
        initThreads();
    }

    private void initThreads() {
        Arrays.fill(limits, MAX_PARALLEL);
        for (int i = 0; i < THREADS; i++) {
            workers.add(
                addThread(Integer.toString(i + 1)).setRecipeMap(RecipeMaps.beamcrafterRecipes)
                    .setCircuitNumber(i + 1));
        }
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTOmegaHadronCollider(mName);
    }

    @Override
    @SideOnly(Side.CLIENT)
    protected SoundResource getActivitySoundLoop() {
        return (clientFlags & OmegaFieldPacket.RUNNING) == 0 ? null : SoundResource.GT_MACHINES_SPINMATRON;
    }

    @Override
    protected SoundResource getProcessStartSound() {
        return SoundResource.GT_MACHINES_LHC_SPIN_UP;
    }

    @Override
    protected int getTimeBetweenProcessSounds() {
        return 200;
    }

    @Override
    protected void sendStartMultiBlockSoundLoop() {
        // GT also checks recipes when a worker finishes. Only start the ring after its first inputs settle.
        if (cycle().startsRing(ringWasRunning, accelerator.pendingStep() != null)) {
            afterInputSettlement(super::sendStartMultiBlockSoundLoop);
        }
    }

    private OmegaCycle cycle() {
        return OmegaCycle.at(mProgresstime, mMaxProgresstime);
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return RecipeMaps.beamcrafterRecipes;
    }

    @Override
    public Collection<RecipeMap<?>> getAvailableRecipeMaps() {
        return Arrays.asList(RecipeMaps.beamcrafterRecipes, RecipeMaps.largeHadronColliderRecipes);
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        return OmegaTooltip.create();
    }

    @Override
    protected MTOmegaHadronColliderGui getGui() {
        return new MTOmegaHadronColliderGui(this);
    }

    @Override
    public int getMaxThreadCount() {
        return THREADS;
    }

    @Override
    public int getMaxParallelRecipes() {
        return MAX_PARALLEL;
    }

    @Override
    protected int getMaxParallelForThread(WorkThread thread) {
        return getParallelLimit(thread.getCircuitNumber() - 1);
    }

    @Override
    protected int getMaxParallelForTask(RecipeTask task) {
        return MAX_PARALLEL;
    }

    @Override
    protected boolean isEnablePerfectOverclock() {
        return false;
    }

    @Override
    protected float getSpeedBonus() {
        return 1F;
    }

    @Override
    public boolean supportsBatchMode() {
        return false;
    }

    @Override
    public boolean supportsPowerPanel() {
        return false;
    }

    @Override
    public boolean supportsSingleRecipeLocking() {
        return false;
    }

    @Override
    public boolean supportsVoidProtection() {
        // Thread workers always protect their outputs. There is no user-selectable voiding mode.
        return false;
    }

    @Override
    protected boolean canUseControllerSlotForRecipe() {
        return false;
    }

    @Override
    protected boolean shouldCheckRecipeThisTick(long tick) {
        return super.shouldCheckRecipeThisTick(tick) || tick % TickTime.SECOND == 0;
    }

    @Override
    public @NotNull CheckRecipeResult checkProcessing() {
        if (!isAllowedToWork() || !beamHatchesReady()) return CheckRecipeResultRegistry.NO_RECIPE;
        finishWorkers();
        OmegaStockingHatches stocking = OmegaStockingHatches.inspect(mDualInputHatches, mInputBusses, mInputHatches);
        if (stocking == OmegaStockingHatches.DUPLICATE) {
            // Two forwarding hooks on one PH master would both extract its entire delta. Stop before any debit.
            stopMachine(ShutDownReasonRegistry.CRITICAL_NONE);
            return SimpleCheckRecipeResult.ofFailurePersistOnShutdown("stocking_bus_fail_extraction");
        }
        boolean newCycle = cycle() == OmegaCycle.IDLE;
        if (newCycle) prepareBeam();
        if (!isAllowedToWork()) return CheckRecipeResultRegistry.NO_RECIPE;
        if (!startWorkers(stocking)) {
            // GT's outer checkRecipe assigns the return value before its final endRecipeProcessing call.
            // Preserve a stocking bus/hatch's persistent extraction failure from an earlier window.
            return checkRecipeResult.wasSuccessful() ? CheckRecipeResultRegistry.NO_RECIPE : checkRecipeResult;
        }
        updateSlots();
        if (accelerator.pendingStep() == null && !hasWork()) {
            if (!newCycle) mLastWorkingTick = mTotalRunTime;
            mMaxProgresstime = mProgresstime = 0;
            lEUt = 0;
            return CheckRecipeResultRegistry.NO_RECIPE;
        }
        if (newCycle) {
            mEfficiency = 10000;
            mEfficiencyIncrease = 10000;
            mProgresstime = 0;
            mMaxProgresstime = TickTime.SECOND;
        }
        lEUt = -getTotalThreadEUt();
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    private void finishWorkers() {
        for (WorkThread worker : workers) {
            if (!worker.isActive() || worker.getProgressTime() < worker.getMaxProgressTime()) continue;
            RecipeTask task = worker.getTasks()
                .get(0);
            if (OmegaOutput.eject(this, task.getOutputItems(), task.getOutputFluids())) {
                onTaskFinished(worker, task);
                worker.clearTasks();
            } else task.setAwaitingOutput(true);
        }
    }

    private boolean startWorkers(OmegaStockingHatches stocking) {
        int[] order = particles.serviceOrder();
        particles.beginMatching();
        // On restart the return ports can supply an already paid worker before its first running tick.
        for (int index : order) {
            OmegaParticleDemand demand = demandOf(workers.get(index));
            if (demand != null) reserveParticles(index, demand);
        }
        return stocking.matchWorkers(
            order,
            index -> limits[index] > 0 && !workers.get(index)
                .isActive(),
            index -> checkAndStartThread(getBaseMetaTileEntity(), workers.get(index)).wasSuccessful(),
            this::refreshStockingInputs);
    }

    private boolean refreshStockingInputs() {
        updateSlots();
        endRecipeProcessing();
        if (!wasLastInputSettlementSuccessful() || !isAllowedToWork()) return false;
        startRecipeProcessing();
        return true;
    }

    private void reserveParticles(int index, OmegaParticleDemand demand) {
        if (particles.reserve(demand)) afterInputSettlement(() -> particles.deliver(index, demand));
    }

    private boolean hasWork() {
        for (WorkThread worker : workers) if (worker.isActive()) return true;
        return false;
    }

    /** Take the booster before workers consume fluids from the same ME snapshot. */
    private void prepareBeam() {
        beamFailure = "";
        if (resetAfterCycle || !beamEnabled) {
            accelerator.reset();
            resetAfterCycle = false;
        }
        if (!beamEnabled) return;
        BeamInformation source = sourceHatch.dataPacket == null ? null : sourceHatch.dataPacket.getContent();
        if (source == null || source.getRate() == 0) {
            beamFailure = "machine.omega.missing_beam";
            return;
        }
        OmegaAccelerator.Step step = accelerator.plan(source, targetEV, targetCycles, boostMode);
        if (step == null) {
            stopMachine(SimpleShutDownReason.ofCritical(accelerator.failureKey()));
        } else if (!consumeOmegaBooster(step.booster())) {
            stopMachine(SimpleShutDownReason.ofCritical("gtnhlanth.boostinterrupt"));
        }
    }

    @Override
    protected long getTotalThreadEUt() {
        // GT's onRunningTick draws the combined load once and handles POWER_LOSS.
        long craft = super.getTotalThreadEUt();
        OmegaAccelerator.Step step = accelerator.pendingStep();
        return step == null ? craft : GTUtility.addSafe(craft, step.eut());
    }

    @Override
    protected void runMachine(IGregTechTileEntity base, long tick) {
        if (!base.isAllowedToWork()) return;
        if (!beamHatchesReady()) {
            stopMachine(ShutDownReasonRegistry.STRUCTURE_INCOMPLETE);
            return;
        }
        // Unlike the circulating source beam, a returned packet is consumable exactly once.
        for (MTEHatchInputBeamline hatch : returnHatches) {
            if (hatch.dataPacket == null) continue;
            BeamInformation beam = hatch.dataPacket.getContent();
            hatch.setContents(null);
            hatch.markDirty();
            if (beam != null && beam.getRate() > 0) {
                particles.receive(beam.getParticleId(), beam.getRate());
                markDirty();
            }
        }
        super.runMachine(base, tick);
        // GT already opens a recipe window on start and at the 20-tick boundary (progress is then zero).
        // A replacement worker starts after this tick's power draw and cannot make progress until the next.
        if (cycle().allowsWorkerCheck() && base.isAllowedToWork() && needsWorkerCheck(tick)) checkRecipe();
    }

    private boolean needsWorkerCheck(long tick) {
        boolean canRetry = false;
        for (int i = 0; i < THREADS; i++) {
            WorkThread worker = workers.get(i);
            if (!worker.isActive()) {
                canRetry |= limits[i] > 0;
            } else if (worker.getProgressTime() >= worker.getMaxProgressTime()) {
                if (!worker.getTasks()
                    .get(0)
                    .isAwaitingOutput()) return true;
                canRetry = true;
            }
        }
        return canRetry && super.shouldCheckRecipeThisTick(tick);
    }

    /** Settle before the scheduler ejects completed tasks so the last packet does not cost another cycle. */
    @Override
    protected void beforePaidTaskProgress() {
        BeamInformation[] outputs = cycle() == OmegaCycle.LAST_TICK ? settleBeam() : null;
        for (int i = 0; i < THREADS; i++) demands[i] = demandOf(workers.get(i));
        particles.distribute(demands);
        if (outputs != null) sendBeams(outputs);
    }

    private BeamInformation[] settleBeam() {
        OmegaAccelerator.Step step = accelerator.pendingStep();
        if (step == null) return null;
        BeamInformation[] outputs = accelerator.commit(step, beamOutputs);
        if (!step.collision()) return null;
        // Quote all eight lanes together so paired particles in different ports can finish the same worker.
        for (int lane = 0; lane < outputs.length; lane++) {
            BeamInformation beam = outputs[lane];
            if (beam != null && isAutoReturn(lane)) particles.returnBeam(beam.getParticleId(), beam.getRate());
        }
        return outputs;
    }

    private void sendBeams(BeamInformation[] outputs) {
        for (int lane = outputs.length - 1; lane >= 0; lane--) {
            BeamInformation beam = outputs[lane];
            if (beam != null && isAutoReturn(lane)) {
                int id = beam.getParticleId();
                int remaining = particles.overflow(id, beam.getRate());
                beam = remaining == 0 ? null : new BeamInformation(beam.getEnergy(), remaining, id, beam.getFocus());
            }
            beamOutputs[lane].dataPacket = beam == null ? null : new BeamLinePacket(beam);
            beamOutputs[lane].markDirty();
        }
    }

    @Override
    public void stopMachine(@NotNull ShutDownReason reason) {
        accelerator.reset();
        super.stopMachine(reason);
    }

    @Override
    public void onDisableWorking() {
        accelerator.reset();
        mProgresstime = 0;
        mMaxProgresstime = 0;
        lEUt = 0;
        super.onDisableWorking();
    }

    @Override
    protected void startBeamTask(WorkThread thread, BeamCrafterMetadata meta, int parallel, long eut, ItemStack[] items,
        FluidStack[] fluids) {
        OmegaParticleDemand demand = new OmegaParticleDemand(meta, parallel);
        RecipeTask task = thread.start(demand.progressLimit(), getRecipeMap(), items, fluids);
        task.setModuleData(demand);
        task.setEUt(eut);
        task.setParallel(parallel);
        reserveParticles(thread.getCircuitNumber() - 1, demand);
    }

    private static OmegaParticleDemand demandOf(WorkThread worker) {
        if (!worker.isActive()) return null;
        return (OmegaParticleDemand) worker.getTasks()
            .get(0)
            .getModuleData();
    }

    @Override
    protected int nextTaskProgress(WorkThread thread, RecipeTask task) {
        OmegaParticleDemand demand = (OmegaParticleDemand) task.getModuleData();
        return demand.progress();
    }

    @Override
    protected void writeTaskData(WorkThread thread, RecipeTask task, NBTTagCompound entry) {
        ((OmegaParticleDemand) task.getModuleData()).write(entry);
    }

    @Override
    protected void readTaskData(WorkThread thread, RecipeTask task, NBTTagCompound entry) {
        task.setModuleData(OmegaParticleDemand.read(entry));
    }

    @Override
    public long getParticleDemand(int id) {
        long total = 0;
        for (WorkThread worker : workers) {
            OmegaParticleDemand demand = demandOf(worker);
            if (demand != null) total += demand.missing(id);
        }
        return total;
    }

    @Override
    public int getParticleStock(int id) {
        return particles.stored(id);
    }

    public boolean hasAutoReturnUpgrade() {
        ItemStack stack = getControllerSlot();
        return stack != null && stack.stackSize > 0 && stack.getItem() == MTItems.omegaAutoReturnUpgrade;
    }

    public boolean isAutoReturn(int lane) {
        return lane >= 0 && lane < beamOutputs.length && (autoMask & (1 << lane)) != 0 && hasAutoReturnUpgrade();
    }

    public void setAutoReturn(int lane, boolean value) {
        if (lane < 0 || lane >= beamOutputs.length || !hasAutoReturnUpgrade()) return;
        if (value) autoMask |= 1 << lane;
        else autoMask &= ~(1 << lane);
        markDirty();
    }

    @Override
    public int getParallelLimit(int index) {
        return index >= 0 && index < THREADS ? limits[index] : 0;
    }

    public void setParallelLimit(int index, int limit) {
        if (index >= 0 && index < THREADS && limit >= 0 && limit <= MAX_PARALLEL && limits[index] != limit) {
            limits[index] = limit;
            scheduleRecipeCheck(RecipeCheckReason.IMMEDIATE);
            markDirty();
        }
    }

    public OmegaAccelerator getAccelerator() {
        return accelerator;
    }

    public String getBeamFailureKey() {
        return beamFailure;
    }

    public boolean isBeamEnabled() {
        return beamEnabled;
    }

    public void setBeamEnabled(boolean enabled) {
        if (beamEnabled == enabled) return;
        beamEnabled = enabled;
        settingsChanged();
    }

    public long getTargetEV() {
        return targetEV;
    }

    public void setTargetEV(long value) {
        if (value < 1 || value > OmegaAccelerator.MAX_TARGET_EV || value == targetEV) return;
        targetEV = value;
        settingsChanged();
    }

    public int getTargetCycles() {
        return targetCycles;
    }

    public void setTargetCycles(int value) {
        if (value < 0 || value > OmegaAccelerator.MAX_CYCLES || value == targetCycles) return;
        targetCycles = value;
        settingsChanged();
    }

    public int getBoostMode() {
        return boostMode;
    }

    public void setBoostMode(int value) {
        if (value < 0 || value > 2 || value == boostMode) return;
        boostMode = value;
        settingsChanged();
    }

    private void settingsChanged() {
        resetAfterCycle = true;
        markDirty();
    }

    public int getThreadParallel(int index) {
        WorkThread worker = getThreadByIndex(index);
        return worker == null ? 0 : worker.getParallel();
    }

    public boolean isThreadAwaitingOutput(int index) {
        WorkThread worker = getThreadByIndex(index);
        return worker != null && worker.isActive()
            && worker.getTasks()
                .get(0)
                .isAwaitingOutput();
    }

    public String getThreadOutputText(int index) {
        WorkThread worker = getThreadByIndex(index);
        if (worker == null || !worker.isActive()) return "";
        if (worker.getOutputItems() != null) {
            for (ItemStack stack : worker.getOutputItems()) {
                if (stack != null && stack.stackSize > 0) return stack.getDisplayName();
            }
        }
        if (worker.getOutputFluids() != null) {
            for (FluidStack stack : worker.getOutputFluids()) {
                if (stack != null && stack.amount > 0) return stack.getLocalizedName();
            }
        }
        return StatCollector.translateToLocalFormatted("machine.omega.thread", index + 1);
    }

    @Override
    protected String getWailaThreadName(String name) {
        return StatCollector.translateToLocalFormatted("machine.omega.thread", name);
    }

    @Override
    protected long getDisplayedProgress(RecipeTask task) {
        return ((OmegaParticleDemand) task.getModuleData()).delivered();
    }

    @Override
    protected long getDisplayedProgressLimit(RecipeTask task) {
        return ((OmegaParticleDemand) task.getModuleData()).total();
    }

    @Override
    protected String formatWailaThreadProgress(NBTTagCompound entry) {
        return StatCollector.translateToLocalFormatted(
            "machine.omega.waila.particles",
            formatNumber(entry.getLong("progress")),
            formatNumber(entry.getLong("duration")));
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        accelerator.save(tag);
        tag.setLong("omegaTargetEV", targetEV);
        tag.setInteger("omegaCycles", targetCycles);
        tag.setInteger("omegaBoost", boostMode);
        tag.setBoolean("omegaDisabled", !beamEnabled);
        tag.setBoolean("omegaReset", resetAfterCycle);
        tag.setInteger("omegaReturn", autoMask);
        particles.save(tag);
        tag.setIntArray("omegaLimits", limits.clone());
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        accelerator.load(tag);
        if (cycle() == OmegaCycle.IDLE) {
            accelerator.cancelStep();
            mMaxProgresstime = 0;
            mProgresstime = 0;
        }
        if (tag.hasKey("omegaTargetEV")) {
            targetEV = Math.clamp(tag.getLong("omegaTargetEV"), 1L, OmegaAccelerator.MAX_TARGET_EV);
            targetCycles = Math.clamp(tag.getInteger("omegaCycles"), 0, OmegaAccelerator.MAX_CYCLES);
            boostMode = Math.clamp(tag.getInteger("omegaBoost"), 0, 2);
            autoMask = tag.getInteger("omegaReturn") & ALL_LANES;
        }
        beamEnabled = !tag.getBoolean("omegaDisabled");
        resetAfterCycle = tag.getBoolean("omegaReset");
        particles.load(tag);
        int[] configured = tag.getIntArray("omegaLimits");
        for (int i = 0; i < THREADS; i++) {
            limits[i] = i < configured.length ? Math.clamp(configured[i], 0, MAX_PARALLEL) : MAX_PARALLEL;
            workers.get(i)
                .getTasks()
                .removeIf(
                    task -> !(task.getModuleData() instanceof OmegaParticleDemand demand)
                        || task.getParallel() > MAX_PARALLEL
                        || task.getMaxProgressTime() != demand.progressLimit()
                        || task.getProgressTime() > demand.progress());
        }
    }

    @Override
    public byte getUpdateData() {
        if (!mMachine || mMaxProgresstime <= 0 || !isAllowedToWork()) return 0;
        OmegaAccelerator.Step step = accelerator.pendingStep();
        int flags = 0;
        if (step != null) {
            flags = step.collision() ? OmegaFieldPacket.COLLIDING : OmegaFieldPacket.ACCELERATING;
            if (autoMask != 0 && hasAutoReturnUpgrade()) flags |= OmegaFieldPacket.AUTO_RETURN;
        }
        if (super.getTotalThreadEUt() > 0) flags |= OmegaFieldPacket.CRAFTING;
        return (byte) flags;
    }

    @Override
    public void onValueUpdate(byte flags) {
        clientFlags = flags;
    }

    @Override
    public void onPostTick(IGregTechTileEntity base, long tick) {
        super.onPostTick(base, tick);
        if (base.isServerSide()) {
            byte flags = getUpdateData();
            ringWasRunning = (flags & (OmegaFieldPacket.ACCELERATING | OmegaFieldPacket.COLLIDING)) != 0;
            fieldSync.tick(this, flags);
        }
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity tile, ForgeDirection side, ForgeDirection facing, int color,
        boolean active, boolean redstone) {
        ITexture casing = Textures.BlockIcons.getCasingTextureForId(Casings.ColliderCasing.getTextureId());
        if (side != facing) return new ITexture[] { casing };
        if (!active || clientFlags == 0) return new ITexture[] { casing, TextureFactory.of(OVERLAY_FRONT_LHC) };
        boolean accelerating = (clientFlags & OmegaFieldPacket.ACCELERATING) != 0;
        return new ITexture[] { casing, TextureFactory.builder()
            .addIcon(accelerating ? OVERLAY_FRONT_LHC_ACCELERATOR : OVERLAY_FRONT_LHC_COLLIDER)
            .extFacing()
            .build(),
            TextureFactory.builder()
                .addIcon(accelerating ? OVERLAY_FRONT_LHC_ACCELERATOR_GLOW : OVERLAY_FRONT_LHC_COLLIDER_GLOW)
                .extFacing()
                .glow()
                .build() };
    }
}
