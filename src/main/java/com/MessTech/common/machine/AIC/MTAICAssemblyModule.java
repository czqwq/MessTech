package com.MessTech.common.machine.AIC;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlock;
import static gregtech.common.misc.WirelessNetworkManager.addEUToGlobalEnergyMap;
import static gregtech.common.misc.WirelessNetworkManager.getUserEU;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.MessTech.common.items.MTDiskTransaction;
import com.MessTech.common.items.MTItemProcessingModule;
import com.MessTech.common.machine.AIC.assembly.AssemblyBusInputs;
import com.MessTech.common.machine.AIC.assembly.AssemblyMETransaction;
import com.MessTech.common.machine.AIC.assembly.AssemblyMachineCatalog;
import com.MessTech.common.machine.AIC.assembly.AssemblyParts;
import com.MessTech.common.machine.AIC.assembly.AssemblyPatternEncoding;
import com.MessTech.common.machine.AIC.assembly.AssemblyRecipeConditions;
import com.MessTech.common.machine.AIC.assembly.AssemblyResources;
import com.MessTech.common.machine.AIC.assembly.AssemblyRun;
import com.MessTech.common.machine.AIC.assembly.AssemblyUpkeep;
import com.MessTech.common.machine.AIC.assembly.AssemblyWorkflow;
import com.MessTech.common.machine.AIC.assembly.AssemblyWorkflowTransfer;
import com.MessTech.common.machine.hatch.MTAssemblyUplinkHatch;
import com.MessTech.common.machine.hatch.MTProcessingModuleHatch;
import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.util.item.AEItemStack;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.HatchElementBuilder;
import gregtech.api.util.ItemEjectionHelper;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.blocks.ItemMachines;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.tileentities.machines.IDualInputHatch;
import gregtech.common.tileentities.machines.multi.purification.MTEPurificationPlant;
import gregtech.common.tileentities.machines.multi.purification.MTEPurificationUnitBase;
import tectech.thing.casing.TTCasingsContainer;

public final class MTAICAssemblyModule extends MTEAICModuleBase {

    public static final int WORKFLOW_COUNT = 120;
    public static final int PACK_OUTPUT = 19;
    public static final int MAX_DISPATCHES_PER_TICK = 1024;
    public static final long DISPATCH_WINDOW_NANOS = 4_000_000L;
    private static final IStructureDefinition<MTEAICModuleBase> STRUCTURE = StructureDefinition
        .<MTEAICModuleBase>builder()
        .addShape("main", MODULE_SHAPE)
        .addElement('A', ofBlock(TTCasingsContainer.GodforgeCasings, 8))
        .addElement(
            'B',
            HatchElementBuilder.<MTEAICModuleBase>builder()
                .adder((machine, tile, index) -> ((MTAICAssemblyModule) machine).addAssemblyHatch(tile, index))
                .hatchClasses(
                    MTProcessingModuleHatch.class,
                    MTAssemblyUplinkHatch.class,
                    MTEHatchInputBus.class,
                    MTEHatchInput.class,
                    MTEHatchOutputBus.class,
                    MTEHatchOutput.class)
                .casingIndex(960)
                .hint(1)
                .buildAndChain(ofBlock(TTCasingsContainer.GodforgeCasings, 0)))
        .addElement('C', ofBlock(TTCasingsContainer.GodforgeCasings, 0))
        .addElement('D', ofBlock(TTCasingsContainer.GodforgeCasings, 1))
        .addElement('E', ofBlock(TTCasingsContainer.GodforgeCasings, 2))
        .addElement('F', ofBlock(TTCasingsContainer.GodforgeCasings, 3))
        .addElement('G', ofBlock(TTCasingsContainer.GodforgeCasings, 4))
        .build();

    private final AssemblyWorkflow[] workflows = new AssemblyWorkflow[WORKFLOW_COUNT];
    private final List<MTProcessingModuleHatch> moduleHatches = new ArrayList<>();
    private final List<MTAssemblyUplinkHatch> uplinks = new ArrayList<>();
    private long revision;
    private String moduleStamp = "";
    private long moduleCacheTick = Long.MIN_VALUE;
    private List<ItemStack> cachedModules = List.of();
    private final Map<AssemblyMachineCatalog.Configuration, Long> moduleQuantities = new HashMap<>();
    private final Map<AssemblyMachineCatalog.Configuration, Integer> infinity = new HashMap<>();
    private final AssemblyUpkeep upkeep = new AssemblyUpkeep();
    private AssemblyUpkeep.Demand busDemand = new AssemblyUpkeep.Demand();
    private AssemblyRun.Completion busWear = new AssemblyRun.Completion();
    private boolean upkeepPaused;
    public String status = "aic.assembly.status.idle";
    public int busWorkflow;
    public long busParallel = Integer.MAX_VALUE;
    public boolean autoEncode;
    private final String[] itemSelectors = new String[WORKFLOW_COUNT];
    private final String[] fluidSelectors = new String[WORKFLOW_COUNT];
    private AssemblyResources busRunning = new AssemblyResources();
    private AssemblyResources busPending = new AssemblyResources();
    private int busRemainingTicks;
    private int busTotalTicks;
    private long busRunningCount;
    private String busRunningName = "";
    private String busPaidEnergy = "0";
    private NBTTagCompound busRunningMachine = new NBTTagCompound();
    private NBTTagCompound busRunningPreview = new NBTTagCompound();
    private int busRunningSlot;
    private long dispatchTick = Long.MIN_VALUE;
    private long dispatchDeadline;
    private int dispatchedThisTick;
    private long receivedThisTick;
    private long boardTick = Long.MIN_VALUE;
    private NBTTagCompound boardLayout = new NBTTagCompound();
    private NBTTagCompound boardMetrics = new NBTTagCompound();
    public final ItemStackHandler patternInventory = new ItemStackHandler(2) {

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot == 0 && AssemblyPatternEncoding.isPattern(stack);
        }

        @Override
        protected void onContentsChanged(int slot) {
            MTAICAssemblyModule.this.markDirty();
        }
    };
    public final ItemStackHandler packaging = new ItemStackHandler(20) {

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            if (slot == PACK_OUTPUT) return false;
            if (slot == 0) return stack != null && stack.getItem() instanceof MTItemProcessingModule;
            if (slot == 1) return stack != null
                && AssemblyMachineCatalog.supportedController(ItemMachines.getMetaTileEntity(stack));
            if (slot == 18) return isStorageDisk(stack);
            return true;
        }

        @Override
        protected void onContentsChanged(int slot) {
            MTAICAssemblyModule.this.markDirty();
        }
    };

    public MTAICAssemblyModule(int id, String name, String regional) {
        super(id, name, regional);
        initializeWorkflows();
    }

    public MTAICAssemblyModule(String name) {
        super(name);
        initializeWorkflows();
    }

    private void initializeWorkflows() {
        for (int i = 0; i < workflows.length; i++) {
            workflows[i] = new AssemblyWorkflow();
            itemSelectors[i] = "";
            fluidSelectors[i] = "";
        }
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTAICAssemblyModule(mName);
    }

    @Override
    public AICModuleGroup getModuleGroup() {
        return AICModuleGroup.ASSEMBLY;
    }

    @Override
    public IStructureDefinition<MTEAICModuleBase> getStructureDefinition() {
        return STRUCTURE;
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new MTAICAssemblyGui(this);
    }

    private boolean addAssemblyHatch(IGregTechTileEntity tile, int texture) {
        if (tile == null) return false;
        if (tile.getMetaTileEntity() instanceof MTProcessingModuleHatch hatch) {
            if (!moduleHatches.contains(hatch)) moduleHatches.add(hatch);
            hatch.updateTexture(texture);
            return true;
        }
        if (tile.getMetaTileEntity() instanceof MTAssemblyUplinkHatch hatch) {
            if (!uplinks.contains(hatch)) uplinks.add(hatch);
            hatch.updateTexture(texture);
            hatch.bind(this);
            return true;
        }
        IMetaTileEntity hatch = tile.getMetaTileEntity();
        if (hatch instanceof IDualInputHatch) return addInputBusToMachineList(tile, texture);
        if (hatch instanceof MTEHatchInputBus || hatch instanceof MTEHatchInput
            || hatch instanceof MTEHatchOutputBus
            || hatch instanceof MTEHatchOutput) return addToMachineList(tile, texture);
        return false;
    }

    @Override
    public void clearHatches() {
        for (MTAssemblyUplinkHatch hatch : uplinks) hatch.unbind(this);
        uplinks.clear();
        moduleHatches.clear();
        moduleCacheTick = Long.MIN_VALUE;
        super.clearHatches();
    }

    @Override
    public void checkMachine(IGregTechTileEntity base, ItemStack stack, List<StructureError> errors) {
        if (!checkPiece("main", 3, 3, 0, errors)) return;
        if (moduleHatches.isEmpty()) errors.add(StructureErrors.of("aic.assembly.structure.missingModules"));
        if (uplinks.isEmpty() && mInputBusses.isEmpty() && mInputHatches.isEmpty() && mDualInputHatches.isEmpty())
            errors.add(StructureErrors.of("aic.assembly.structure.missingUplink"));
        if (uplinks.isEmpty() && mOutputBusses.isEmpty() && mOutputHatches.isEmpty())
            errors.add(StructureErrors.of("aic.assembly.structure.missingOutputs"));
    }

    public void requestAssemblyStructureCheck() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || !base.isServerSide()) return;
        checkStructure(true, base);
        revision++;
        markDirty();
    }

    public String diagnosticState() {
        return StatCollector.translateToLocalFormatted(
            "aic.assembly.structure.state",
            StatCollector.translateToLocal(isConnected() ? "aic.assembly.linked" : "aic.assembly.disconnected"),
            StatCollector.translateToLocal(mMachine ? "aic.assembly.formed" : "aic.assembly.unformed"),
            StatCollector.translateToLocal(
                getBaseMetaTileEntity().isAllowedToWork() ? "aic.assembly.enabled" : "aic.assembly.disabled"),
            moduleHatches.size(),
            uplinks.size());
    }

    public boolean ready() {
        return mMachine && isConnected()
            && getBaseMetaTileEntity() != null
            && getBaseMetaTileEntity().isAllowedToWork();
    }

    public long revision() {
        return revision;
    }

    @Override
    public void setProcessingVoltage(long value) {
        super.setProcessingVoltage(value);
        revision++;
        markDirty();
    }

    public AssemblyWorkflow workflow(int slot) {
        return workflows[Math.clamp(slot, 0, WORKFLOW_COUNT - 1)];
    }

    public void importWorkflow(int slot, String text) {
        try {
            var bundle = AssemblyWorkflowTransfer.importWorkflow(text);
            AssemblyWorkflow imported = bundle.workflow();
            if (!hasModules(imported.compile())) throw new IllegalArgumentException("modules");
            workflows[slot] = imported;
            itemSelectors[slot] = bundle.items();
            fluidSelectors[slot] = bundle.fluids();
            changed(slot);
            status = "aic.assembly.status.imported";
        } catch (RuntimeException invalid) {
            status = "aic.assembly.status.transferFailed";
        }
    }

    public String outputSelector(int slot, boolean fluids) {
        return (fluids ? fluidSelectors : itemSelectors)[slot];
    }

    public void setOutputSelector(int slot, boolean fluids, String value) {
        String selector = value.substring(0, Math.min(256, value.length()));
        if (outputSelector(slot, fluids).equals(selector)) return;
        (fluids ? fluidSelectors : itemSelectors)[slot] = selector;
        revision++;
        markDirty();
    }

    public AssemblyResources declaredOutputs(int slot, AssemblyWorkflow.Compiled compiled) {
        return AssemblyPatternEncoding.select(compiled.outputs(), itemSelectors[slot], fluidSelectors[slot]);
    }

    public void setBusWorkflow(int slot) {
        busWorkflow = Math.clamp(slot, 0, WORKFLOW_COUNT - 1);
        markDirty();
    }

    public static boolean isStorageDisk(ItemStack stack) {
        return MTDiskTransaction.supports(stack) || stack != null && AEApi.instance()
            .registries()
            .cell()
            .getCellInventory(stack.copy(), null, StorageChannel.ITEMS) != null;
    }

    public void changed(int slot) {
        workflows[slot].published = false;
        revision++;
        markDirty();
    }

    public void publish(int slot) {
        try {
            AssemblyWorkflow.Compiled compiled = workflow(slot).compile();
            if (compiled.outputs()
                .isEmpty()
                || compiled.inputs()
                    .isEmpty()) {
                changed(slot);
                status = compiled.outputs()
                    .isEmpty() ? "aic.assembly.status.noNetOutputs" : "aic.assembly.status.noNetInputs";
                return;
            }
            if (!hasModules(compiled)) throw new IllegalArgumentException("modules");
            try {
                declaredOutputs(slot, compiled);
            } catch (IllegalArgumentException invalid) {
                changed(slot);
                status = "aic.assembly.status.outputSelectors";
                return;
            }
            if (!hasRecipeEnvironment(compiled)) {
                changed(slot);
                status = "aic.assembly.status.environment";
                return;
            }
            if (compiled.voltage() > getProcessingVoltage()) {
                changed(slot);
                status = "aic.assembly.gui.voltageLow";
                return;
            }
            workflow(slot).published = true;
            revision++;
            status = "aic.assembly.status.published";
            markDirty();
        } catch (RuntimeException invalid) {
            changed(slot);
            status = "aic.assembly.status.invalid";
        }
    }

    public List<ItemStack> installedModules() {
        if (getBaseMetaTileEntity() == null || getBaseMetaTileEntity().getWorld() == null) return List.of();
        long tick = getBaseMetaTileEntity().getWorld()
            .getTotalWorldTime();
        if (moduleCacheTick == tick) return cachedModules;
        List<ItemStack> modules = new ArrayList<>();
        moduleQuantities.clear();
        infinity.clear();
        long plants = 0;
        List<AssemblyMachineCatalog.Configuration> configurations = new ArrayList<>();
        for (MTProcessingModuleHatch hatch : moduleHatches) {
            if (!hatch.isValid()) continue;
            for (int i = 0; i < hatch.getSizeInventory(); i++) {
                ItemStack stack = hatch.getStackInSlot(i);
                AssemblyMachineCatalog.Configuration configuration = AssemblyMachineCatalog.resolve(stack);
                if (configuration != null) {
                    modules.add(stack.copy());
                    configurations.add(configuration.identity());
                    if (configuration.machine() instanceof MTEPurificationPlant)
                        plants = Math.max(plants, MTItemProcessingModule.quantity(stack));
                }
            }
        }
        for (int i = 0; i < modules.size(); i++) {
            ItemStack stack = modules.get(i);
            var configuration = configurations.get(i);
            long quantity = MTItemProcessingModule.quantity(stack);
            if (!MTItemProcessingModule.isDebug(stack) && configuration.machine() instanceof MTEPurificationUnitBase<?>
                && quantity > plants) continue;
            moduleQuantities.merge(configuration, quantity, (x, y) -> x + Math.min(Long.MAX_VALUE - x, y));
            int target = stack.getTagCompound()
                .getCompoundTag("assembly")
                .getInteger("infinityTargetParallel");
            infinity.merge(configuration, Math.max(1, target), Math::min);
        }
        cachedModules = List.copyOf(modules);
        moduleCacheTick = tick;
        return cachedModules;
    }

    long moduleQuantity(ItemStack module) {
        AssemblyMachineCatalog.Configuration wanted = AssemblyMachineCatalog.resolve(module);
        if (wanted == null) return 0;
        installedModules();
        return moduleQuantities.getOrDefault(wanted.identity(), 0L);
    }

    public boolean hasModules(AssemblyWorkflow.Compiled compiled) {
        try {
            runPlan(compiled);
            return true;
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    AssemblyRun runPlan(AssemblyWorkflow.Compiled compiled) {
        installedModules();
        AssemblyResources available = new AssemblyResources();
        if (compiled.steps()
            .stream()
            .anyMatch(step -> {
                var machine = AssemblyMachineCatalog.resolve(step.module())
                    .machine();
                return machine instanceof gregtech.common.tileentities.machines.multi.MTESpinmatron
                    || machine.getClass()
                        .getSimpleName()
                        .equals("TST_BiosphereIII");
            })) {
            // Stocking hatches expose only their filters outside a recipe processing window.
            startRecipeProcessing();
            try {
                available = new AssemblyBusInputs(getStoredInputs(), getStoredFluids()).snapshot();
            } finally {
                endRecipeProcessing();
            }
        }
        return new AssemblyRun(compiled, moduleQuantities, infinity, getProcessingVoltage(), available);
    }

    public boolean hasRecipeEnvironment(AssemblyWorkflow.Compiled compiled) {
        for (AssemblyWorkflow.Step step : compiled.steps()) {
            if (MTItemProcessingModule.isDebug(step.module())) continue;
            GTRecipe recipe = step.resolve();
            if (recipe == null || !AssemblyRecipeConditions.environmentPermits(this, recipe)) return false;
        }
        return true;
    }

    private long speed(long quantity) {
        // BottledChaosModuleStacking.speed: triangular costs through 36, then eight modules per speed level.
        if (quantity >= 36) return 8 + (quantity - 36) / 8;
        long speed = 1;
        while ((speed + 1) * (speed + 2) / 2 <= quantity) speed++;
        return speed;
    }

    int cycleTicks(AssemblyWorkflow.Compiled compiled) {
        long speed = Long.MAX_VALUE;
        for (AssemblyWorkflow.Step step : compiled.steps()) if (!(AssemblyMachineCatalog.resolve(step.module())
            .machine() instanceof tectech.thing.metaTileEntity.multi.godforge.MTEBaseModule))
            speed = Math.min(speed, speed(moduleQuantity(step.module())));
        if (speed == Long.MAX_VALUE) speed = 1;
        return (int) Math.max(1L, MTAssemblyUplinkHatch.CYCLE_TICKS / Math.max(1, speed));
    }

    @Override
    public CheckRecipeResult checkProcessing() {
        // Native GT progress is not used: both paths persist their own long-count output buffers.
        return CheckRecipeResultRegistry.NO_RECIPE;
    }

    @Override
    protected boolean supportsCraftingMEBuffer() {
        return true;
    }

    /** Shared across all uplinks so a large CPU cannot spend an unbounded tick in dispatch callbacks. */
    public boolean dispatchBudgetAvailable() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.getWorld() == null) return false;
        long tick = base.getWorld()
            .getTotalWorldTime();
        long now = System.nanoTime();
        if (dispatchTick != tick) {
            dispatchTick = tick;
            dispatchedThisTick = 0;
            receivedThisTick = 0;
            dispatchDeadline = now + DISPATCH_WINDOW_NANOS;
        }
        return dispatchedThisTick < MAX_DISPATCHES_PER_TICK && now - dispatchDeadline < 0;
    }

    public void recordAcceptedDispatch(long batches) {
        dispatchedThisTick++;
        receivedThisTick += Math.min(Long.MAX_VALUE - receivedThisTick, batches);
    }

    public static NBTTagCompound workflowMachine(AssemblyWorkflow workflow) {
        if (workflow.steps.isEmpty()) return new NBTTagCompound();
        ItemStack module = workflow.steps.get(0)
            .module();
        if (module == null || !module.hasTagCompound()) return new NBTTagCompound();
        return (NBTTagCompound) module.getTagCompound()
            .getCompoundTag("assembly")
            .getCompoundTag("controller")
            .copy();
    }

    public static NBTTagCompound outputPreview(AssemblyResources outputs) {
        NBTTagCompound tag = new NBTTagCompound();
        IAEStack<?> first = outputs.firstStack();
        if (first == null) return tag;
        if (first instanceof IAEItemStack item) {
            ItemStack icon = item.getItemStack()
                .copy();
            icon.stackSize = 1;
            tag.setTag("icon", icon.writeToNBT(new NBTTagCompound()));
        } else {
            FluidStack icon = ((IAEFluidStack) first).getFluidStack()
                .copy();
            icon.amount = 1;
            tag.setTag("fluidStack", icon.writeToNBT(new NBTTagCompound()));
        }
        tag.setLong("amount", first.getStackSize());
        tag.setInteger("chance", 10000);
        return tag;
    }

    public NBTTagCompound processingLayout() {
        updateProcessingBoard();
        return boardLayout;
    }

    public NBTTagCompound processingMetrics() {
        updateProcessingBoard();
        return boardMetrics;
    }

    private void updateProcessingBoard() {
        var base = getBaseMetaTileEntity();
        long tick = base == null || base.getWorld() == null ? 0
            : base.getWorld()
                .getTotalWorldTime();
        if (boardTick == tick / 5) return;
        boardTick = tick / 5;
        NBTTagList rows = new NBTTagList();
        NBTTagCompound entries = new NBTTagCompound();
        boolean busInFlight = busRemainingTicks > 0 || !busPending.isEmpty();
        if (busInFlight || !workflow(busWorkflow).steps.isEmpty()) {
            NBTTagCompound row = new NBTTagCompound();
            row.setString("id", "bus");
            row.setInteger("source", 0);
            row.setInteger("index", (busInFlight ? busRunningSlot : busWorkflow) + 1);
            row.setString("name", busInFlight ? busRunningName : workflow(busWorkflow).name);
            row.setTag("machine", busInFlight ? busRunningMachine : workflowMachine(workflow(busWorkflow)));
            NBTTagCompound preview = busInFlight ? busRunningPreview : new NBTTagCompound();
            if (!busInFlight) {
                try {
                    preview = outputPreview(
                        workflow(busWorkflow).compile()
                            .outputs());
                } catch (RuntimeException invalid) { /* Keep an invalid editable workflow visible. */ }
            }
            row.setTag("preview", preview);
            rows.appendTag(row);
            NBTTagCompound metric = new NBTTagCompound();
            metric.setLong("batch", busInFlight ? busRunningCount : 0);
            metric.setInteger("total", busInFlight ? busTotalTicks : 0);
            metric.setInteger("progress", busInFlight ? Math.max(0, busTotalTicks - busRemainingTicks) : 0);
            metric.setInteger(
                "state",
                busRemainingTicks > 0 ? (ready() && !upkeepPaused ? 1 : 3) : (!busPending.isEmpty() ? 2 : 4));
            entries.setTag("bus", metric);
        }
        for (int i = 0; i < uplinks.size(); i++) {
            MTAssemblyUplinkHatch hatch = uplinks.get(i);
            if (hatch.isValid() && hatch.belongsTo(this))
                hatch.appendProcessingRows(rows, entries, i + 1, ready() && !upkeepPaused);
        }
        Set<Integer> represented = new HashSet<>();
        for (int i = 0; i < rows.tagCount(); i++) {
            var row = rows.getCompoundTagAt(i);
            if (row.getInteger("source") == 1 && row.hasKey("workflowSlot"))
                represented.add(row.getInteger("workflowSlot"));
        }
        for (int i = 0; i < WORKFLOW_COUNT; i++) {
            if (!workflow(i).published || represented.contains(i)) continue;
            NBTTagCompound row = new NBTTagCompound();
            String id = "workflow_" + i;
            row.setString("id", id);
            row.setString("name", workflow(i).name);
            row.setInteger("source", 2);
            row.setInteger("index", i + 1);
            row.setTag("machine", workflowMachine(workflow(i)));
            try {
                row.setTag(
                    "preview",
                    outputPreview(
                        workflow(i).compile()
                            .outputs()));
            } catch (RuntimeException invalid) { /* Publication validation remains authoritative. */ }
            rows.appendTag(row);
            NBTTagCompound metric = new NBTTagCompound();
            metric.setInteger("state", 4);
            entries.setTag(id, metric);
        }
        int running = 0;
        BigInteger queued = BigInteger.ZERO;
        for (int i = 0; i < rows.tagCount(); i++) {
            var metric = entries.getCompoundTag(
                rows.getCompoundTagAt(i)
                    .getString("id"));
            if (metric.getInteger("total") > 0 && metric.getInteger("state") != 2) running++;
            queued = queued.add(BigInteger.valueOf(metric.getLong("queued")));
        }
        boardLayout = new NBTTagCompound();
        boardLayout.setTag("rows", rows);
        boardMetrics = new NBTTagCompound();
        boardMetrics.setTag("entries", entries);
        boardMetrics.setInteger("running", running);
        boardMetrics.setString("queued", String.format("%,d", queued));
        boardMetrics.setLong("received", dispatchTick == tick ? receivedThisTick : 0);
    }

    public int processingTotalTicks() {
        if (busRemainingTicks > 0) return busTotalTicks;
        for (MTAssemblyUplinkHatch hatch : uplinks)
            if (hatch.isValid() && hatch.belongsTo(this) && hatch.remainingTicks() > 0) return hatch.totalTicks();
        return 0;
    }

    public int processingRemainingTicks() {
        if (busRemainingTicks > 0) return busRemainingTicks;
        for (MTAssemblyUplinkHatch hatch : uplinks)
            if (hatch.isValid() && hatch.belongsTo(this) && hatch.remainingTicks() > 0) return hatch.remainingTicks();
        return 0;
    }

    public NBTTagCompound runtimeState() {
        NBTTagCompound tag = new NBTTagCompound();
        int total = processingTotalTicks();
        tag.setInteger("total", total);
        tag.setInteger("progress", Math.max(0, total - processingRemainingTicks()));
        tag.setBoolean("working", total > 0 && ready() && !upkeepPaused);
        tag.setBoolean("autoEncode", autoEncode);
        tag.setInteger("workflow", busWorkflow + 1);
        tag.setLong("parallel", busRunningCount);
        tag.setString("energy", busPaidEnergy);
        tag.setString("name", busRemainingTicks > 0 ? busRunningName : workflow(busWorkflow).name);
        if (busRemainingTicks <= 0) {
            for (MTAssemblyUplinkHatch hatch : uplinks) {
                if (!hatch.isValid() || !hatch.belongsTo(this) || hatch.remainingTicks() <= 0) continue;
                tag.setBoolean("uplinkActive", true);
                tag.setString("energy", hatch.paidEnergy());
                tag.setString("name", hatch.runningName());
                tag.setLong("parallel", hatch.runningCount());
                break;
            }
        }

        tag.setInteger("uplinks", uplinks.size());
        tag.setInteger("inputBuses", mInputBusses.size() + mDualInputHatches.size());
        tag.setInteger("inputHatches", mInputHatches.size());
        tag.setInteger("outputBuses", mOutputBusses.size());
        tag.setInteger("outputHatches", mOutputHatches.size());
        return tag;
    }

    public NBTTagCompound runtimeContents() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag("pending", busPending.write());
        tag.setTag("running", busRunning.write());
        NBTTagList queued = new NBTTagList();
        for (MTAssemblyUplinkHatch hatch : uplinks) {
            if (!hatch.isValid() || !hatch.belongsTo(this)) continue;
            for (var job : hatch.jobs()) {
                NBTTagCompound row = new NBTTagCompound();
                row.setString("name", job.workflow.name);
                row.setLong("count", job.count);
                queued.appendTag(row);
            }
        }
        tag.setTag("queued", queued);
        return tag;
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        int total = processingTotalTicks();
        tag.setInteger("maxProgress", total);
        tag.setInteger("progress", Math.max(0, total - processingRemainingTicks()));
        tag.setFloat("efficiency", total > 0 ? 100.0F : 0.0F);
        tag.setBoolean("isActive", ready() && !upkeepPaused && total > 0);
    }

    private void flushBusOutputs() {
        for (IAEStack<?> stack : busPending.stacks()) {
            // Bounded work per tick; leftovers stay long-valued in the saved buffer.
            long left = stack.getStackSize();
            for (int attempt = 0; attempt < 4 && left > 0; attempt++) {
                int amount = (int) Math.min(left, Integer.MAX_VALUE);
                int accepted;
                if (stack instanceof IAEItemStack item) {
                    ItemStack chunk = item.getItemStack()
                        .copy();
                    chunk.stackSize = amount;
                    ItemEjectionHelper eject = new ItemEjectionHelper(getOutputBusses(), true);
                    accepted = eject.ejectStack(chunk);
                    eject.commit();
                } else {
                    FluidStack chunk = ((IAEFluidStack) stack).getFluidStack()
                        .copy();
                    chunk.amount = amount;
                    addOutputPartial(chunk, getOutputHatches(), true);
                    accepted = amount - chunk.amount;
                }
                if (accepted <= 0) break;
                busPending.add(stack, -accepted);
                left -= accepted;
                markDirty();
            }
        }
        ItemStack encoded = patternInventory.getStackInSlot(1);
        if (encoded != null) {
            ItemStack chunk = encoded.copy();
            ItemEjectionHelper eject = new ItemEjectionHelper(getOutputBusses(), true);
            int accepted = eject.ejectStack(chunk);
            eject.commit();
            if (accepted > 0) patternInventory.setStackInSlot(1, chunk.stackSize <= 0 ? null : chunk);
        }
    }

    private List<AssemblyBusInputs> busInputGroups() {
        List<AssemblyBusInputs> groups = new ArrayList<>();
        for (IDualInputHatch hatch : mDualInputHatches) {
            var inventories = hatch.inventories();
            while (inventories.hasNext()) {
                var inventory = inventories.next();
                if (inventory.isEmpty()) continue;
                ItemStack[] items = inventory.getItemInputs();
                FluidStack[] fluids = inventory.getFluidInputs();
                groups.add(
                    new AssemblyBusInputs(
                        items == null ? List.of() : Arrays.asList(items),
                        fluids == null ? List.of() : Arrays.asList(fluids)));
            }
        }
        groups.add(new AssemblyBusInputs(getStoredInputs(), getStoredFluids()));
        return groups;
    }

    private List<AssemblyUpkeep.Demand> activeDemands() {
        List<AssemblyUpkeep.Demand> demands = new ArrayList<>();
        if (busRemainingTicks > 1 || busRemainingTicks == 1 && busPending.isEmpty() && canFinish(busWear))
            demands.add(busDemand);
        for (var hatch : uplinks) {
            if (hatch.isValid() && hatch.belongsTo(this) && hatch.advancing()) demands.add(hatch.upkeep());
        }
        return demands;
    }

    private boolean pay(AssemblyResources cost) {
        return pay(cost, cost);
    }

    private boolean pay(AssemblyResources cost, AssemblyResources required) {
        if (required.isEmpty()) return true;
        try (AssemblyMETransaction transaction = new AssemblyMETransaction()) {
            AssemblyBusInputs supplies = null;
            boolean committed = false;
            try {
                startRecipeProcessing();
                checkRecipeResult = CheckRecipeResultRegistry.SUCCESSFUL;
                try {
                    supplies = new AssemblyBusInputs(getStoredInputs(), getStoredFluids());
                    if (supplies.parallels(required, 1) == 0) return false;
                    supplies.consume(cost, 1);
                } finally {
                    endRecipeProcessing();
                }
                committed = checkRecipeResult.wasSuccessful();
                return committed;
            } finally {
                if (!committed && supplies != null) {
                    supplies.restoreLocalInputs();
                    busPending.addAll(transaction.rollback(), 1);
                }
                updateSlots();
            }
        }
    }

    public boolean canFinish(AssemblyRun.Completion completion) {
        if (completion.empty()) return true;
        installedModules();
        return completion.ready(moduleQuantities);
    }

    public boolean finishWear(AssemblyRun.Completion completion) {
        if (completion.empty()) return true;
        if (!completion.finish(moduleHatches, this::pay)) {
            status = "aic.assembly.status.electrode";
            return false;
        }
        moduleCacheTick = Long.MIN_VALUE;
        revision++;
        markDirty();
        return true;
    }

    private void advanceBus() {
        if (busRemainingTicks > 0) {
            if (busRemainingTicks == 1 && (!busPending.isEmpty() || !finishWear(busWear))) return;
            busRemainingTicks--;
            if (busRemainingTicks == 0) {
                if (busPending.isEmpty()) busPending = busRunning;
                else busPending.addAll(busRunning, 1);
                busRunning = new AssemblyResources();
            }
            markDirty();
        }
        if (busRemainingTicks > 0 || !busPending.isEmpty()) return;
        if ((mInputBusses.isEmpty() && mInputHatches.isEmpty() && mDualInputHatches.isEmpty())
            || (mOutputBusses.isEmpty() && mOutputHatches.isEmpty())
            || workflow(busWorkflow).steps.isEmpty()) return;
        AssemblyBusInputs selected = null;
        AssemblyBusInputs supplies = null;
        BigInteger paid = BigInteger.ZERO;
        boolean committed = false;
        AssemblyMETransaction transaction = new AssemblyMETransaction();
        try {
            var compiled = workflow(busWorkflow).compile();
            AssemblyRun run = runPlan(compiled);
            if (compiled.outputs()
                .isEmpty()) {
                status = "aic.assembly.status.invalid";
                return;
            }
            if (!hasRecipeEnvironment(compiled)) {
                status = "aic.assembly.status.environment";
                return;
            }
            if (compiled.voltage() > getProcessingVoltage() || ownerUUID == null) {
                status = "aic.assembly.status.power";
                return;
            }
            long limit = Math.min(
                Math.min(busParallel, Integer.MAX_VALUE),
                compiled.outputs()
                    .maximumMultiplier());
            limit = Math.min(
                limit,
                compiled.inputs()
                    .maximumMultiplier());
            limit = Math.min(
                limit,
                getUserEU(ownerUUID).divide(run.energy)
                    .min(BigInteger.valueOf(Long.MAX_VALUE))
                    .longValue());
            if (limit <= 0) {
                status = "aic.assembly.status.power";
                return;
            }
            AssemblyResources outputs = null;
            AssemblyRun.Completion wear = null;
            long count = 0;
            startRecipeProcessing();
            checkRecipeResult = CheckRecipeResultRegistry.SUCCESSFUL;
            try {
                var groups = busInputGroups();
                supplies = groups.get(groups.size() - 1);
                AssemblyResources reserve = upkeep.reserve(activeDemands(), run.upkeep);
                reserve.addAll(run.roundItems, 1);
                if (supplies.parallels(reserve, 1) == 0) {
                    status = "aic.assembly.status.upkeep";
                    return;
                }
                for (AssemblyBusInputs group : groups) {
                    count = group.parallels(compiled.inputs(), limit);
                    if (group == supplies && !reserve.isEmpty()) {
                        var available = supplies.snapshot();
                        available.addAll(reserve, -1);
                        for (var input : compiled.inputs()
                            .stacks()) count = Math.min(count, available.amount(input) / input.getStackSize());
                    }
                    if (count <= 0) continue;
                    wear = run.completion(count);
                    outputs = new AssemblyResources();
                    outputs.addAll(compiled.outputs(), count);
                    BigInteger cost = run.energy.multiply(BigInteger.valueOf(count));
                    if (!addEUToGlobalEnergyMap(ownerUUID, cost.negate())) return;
                    paid = cost;
                    selected = group;
                    group.consume(compiled.inputs(), count);
                    supplies.consume(run.roundItems, 1);
                    break;
                }
            } finally {
                // Stocking ME buses/hatches perform their actual extraction here. Never release outputs before it.
                endRecipeProcessing();
            }
            if (!checkRecipeResult.wasSuccessful()) {
                status = "aic.assembly.status.inputTransactionFailed";
                return;
            }
            if (selected == null) {
                status = "aic.assembly.status.waitingInputs";
                return;
            }
            busDemand = run.upkeep;
            busWear = wear;
            busRunning = outputs;
            busRemainingTicks = busTotalTicks = cycleTicks(compiled);
            busRunningName = workflow(busWorkflow).name;
            busRunningCount = count;
            busRunningSlot = busWorkflow;
            busRunningMachine = workflowMachine(workflow(busWorkflow));
            busRunningPreview = outputPreview(compiled.outputs());
            costingEU = paid;
            costingEUText = paid.toString();
            busPaidEnergy = paid.toString();
            status = "aic.assembly.status.running";
            committed = true;
            markDirty();
        } catch (RuntimeException invalid) {
            status = "aic.assembly.status.invalid";
        } finally {
            try {
                if (selected != null && !committed) {
                    selected.restoreLocalInputs();
                    if (supplies != null && selected != supplies) supplies.restoreLocalInputs();
                    busPending.addAll(transaction.rollback(), 1);
                    if (paid.signum() > 0) addEUToGlobalEnergyMap(ownerUUID, paid);
                    busRunning = new AssemblyResources();
                    busRemainingTicks = busTotalTicks = 0;
                    markDirty();
                }
            } finally {
                transaction.close();
                updateSlots();
            }
        }
    }

    public void encodePattern() {
        if (patternInventory.getStackInSlot(1) != null) {
            status = "aic.assembly.status.patternBlocked";
            return;
        }
        try {
            AssemblyWorkflow program = workflow(busWorkflow);
            if (!hasModules(program.compile())) throw new IllegalArgumentException("modules");
            ItemStack encoded = AssemblyPatternEncoding
                .encode(program, itemSelectors[busWorkflow], fluidSelectors[busWorkflow]);
            ItemStack blank = patternInventory.getStackInSlot(0);
            if (AssemblyPatternEncoding.isPattern(blank)) {
                patternInventory.extractItem(0, 1, false);
                patternInventory.setStackInSlot(1, encoded);
                status = "aic.assembly.status.encoded";
                markDirty();
                return;
            }
            encodeFromBus(encoded);
        } catch (RuntimeException invalid) {
            status = "aic.assembly.status.patternFailed";
        }
    }

    private void encodeFromBus(ItemStack encoded) {
        ItemStack source = null;
        boolean committed = false;
        try (AssemblyMETransaction transaction = new AssemblyMETransaction()) {
            try {
                checkRecipeResult = CheckRecipeResultRegistry.SUCCESSFUL;
                startRecipeProcessing();
                try {
                    for (ItemStack input : getStoredInputs()) {
                        if (input.stackSize <= 0 || !AssemblyPatternEncoding.isPattern(input)) continue;
                        source = input;
                        input.stackSize--;
                        break;
                    }
                } finally {
                    endRecipeProcessing();
                }
                if (!checkRecipeResult.wasSuccessful()) {
                    status = "aic.assembly.status.inputTransactionFailed";
                } else if (source == null) {
                    status = "aic.assembly.status.noBlankPattern";
                } else {
                    patternInventory.setStackInSlot(1, encoded);
                    committed = true;
                    status = "aic.assembly.status.encoded";
                    markDirty();
                }
            } finally {
                if (!committed && source != null) {
                    // A local stack is the inventory itself. An ME stack only mirrors the network.
                    source.stackSize++;
                    busPending.addAll(transaction.rollback(), 1);
                    markDirty();
                }
            }
        } finally {
            updateSlots();
        }
    }

    @Override
    public void onPostTick(IGregTechTileEntity base, long tick) {
        super.onPostTick(base, tick);
        if (!base.isServerSide()) return;
        if (tick % 20 == 0) {
            String stamp = installedModules().stream()
                .map(
                    stack -> stack.getTagCompound()
                        .toString())
                .reduce(
                    AssemblyRecipeConditions.environmentStamp(this) + "/" + getProcessingVoltage(),
                    (left, right) -> left + right);
            // A change in boost fluid or culture availability can make a previously rejected AE offer valid.
            boolean dynamicInputs = moduleQuantities.keySet()
                .stream()
                .anyMatch(
                    source -> source.machine() instanceof gregtech.common.tileentities.machines.multi.MTESpinmatron
                        || source.machine()
                            .getClass()
                            .getSimpleName()
                            .equals("TST_BiosphereIII"));
            if (ready() && dynamicInputs) {
                startRecipeProcessing();
                try {
                    var supplies = new AssemblyBusInputs(getStoredInputs(), getStoredFluids()).snapshot();
                    boolean boost = supplies.amount(
                        appeng.util.item.AEFluidStack
                            .create(gregtech.api.enums.Materials.BiocatalyzedPropulsionFluid.getFluid(1)))
                        > 0;
                    stamp += "/" + boost;
                    for (var program : workflows) {
                        if (!program.published) continue;
                        for (var step : program.steps) {
                            GTRecipe recipe = step.resolve();
                            if (recipe != null && recipe.mSpecialItems instanceof ItemStack culture)
                                stamp += "/" + (supplies.amount(AEItemStack.create(culture)) > 0);
                        }
                    }
                } finally {
                    endRecipeProcessing();
                }
            }
            if (!stamp.equals(moduleStamp)) {
                moduleStamp = stamp;
                revision++;
            }
        }
        if (mMachine) flushBusOutputs();
        if (!ready()) {
            if (processingTotalTicks() > 0) status = "aic.assembly.status.paused";
            base.setActive(false);
            return;
        }
        try {
            upkeepPaused = !upkeep.advance(activeDemands(), this::pay);
        } catch (ArithmeticException overflow) {
            upkeepPaused = true;
        }
        if (!upkeepPaused && processingTotalTicks() > 0) markDirty();
        if (upkeepPaused) {
            status = "aic.assembly.status.upkeep";
            base.setActive(false);
            return;
        }
        if (status.equals("aic.assembly.status.electrode")) status = "aic.assembly.status.idle";
        advanceBus();
        if (autoEncode && tick % 20 == 0) encodePattern();
        boolean working = busRemainingTicks > 0;
        for (MTAssemblyUplinkHatch hatch : uplinks) {
            if (!hatch.isValid() || !hatch.belongsTo(this)) continue;
            hatch.advance();
            if (!hatch.canStart()) {
                working |= hatch.remainingTicks() > 0;
                continue;
            }
            for (MTAssemblyUplinkHatch.Job job : hatch.jobs()) {
                AssemblyWorkflow.Compiled compiled = job.resolve();
                if (compiled == null) {
                    status = "aic.assembly.status.invalid";
                    continue;
                }
                AssemblyRun run;
                AssemblyResources reserve;
                try {
                    run = runPlan(compiled);
                    reserve = upkeep.reserve(activeDemands(), run.upkeep);
                    reserve.addAll(run.roundItems, 1);
                } catch (RuntimeException invalid) {
                    status = "aic.assembly.status.invalid";
                    continue;
                }
                if (compiled.voltage() > getProcessingVoltage() || ownerUUID == null) {
                    status = "aic.assembly.status.power";
                    continue;
                }
                if (!hasRecipeEnvironment(compiled)) {
                    status = "aic.assembly.status.environment";
                    continue;
                }
                long count = Math.min(job.count, Integer.MAX_VALUE);
                count = Math.min(
                    count,
                    compiled.outputs()
                        .maximumMultiplier());
                if (run.energy.signum() > 0) count = Math.min(
                    count,
                    getUserEU(ownerUUID).divide(run.energy)
                        .min(BigInteger.valueOf(Long.MAX_VALUE))
                        .longValue());
                if (count <= 0) {
                    status = "aic.assembly.status.power";
                    continue;
                }
                BigInteger cost = run.energy.multiply(BigInteger.valueOf(count));
                AssemblyRun.Completion wear;
                int ticks;
                try {
                    wear = run.completion(count);
                    ticks = cycleTicks(compiled);
                } catch (RuntimeException invalid) {
                    status = "aic.assembly.status.invalid";
                    continue;
                }
                if (!addEUToGlobalEnergyMap(ownerUUID, cost.negate())) continue;
                if (!pay(run.roundItems, reserve)) {
                    addEUToGlobalEnergyMap(ownerUUID, cost);
                    status = "aic.assembly.status.upkeep";
                    continue;
                }
                hatch.start(job, count, ticks, cost.toString(), run.upkeep, wear);
                costingEU = cost;
                costingEUText = cost.toString();
                status = "aic.assembly.status.running";
                working = true;
                break;
            }
        }
        if (status.equals("aic.assembly.status.electrode")) working = false;
        else if (working) status = "aic.assembly.status.running";
        else if (!busPending.isEmpty() || uplinks.stream()
            .anyMatch(hatch -> hatch.isValid() && hatch.hasPendingOutputs()))
            status = "aic.assembly.status.waitingOutputs";
        else if (status.equals("aic.assembly.status.running") || status.equals("aic.assembly.status.waitingOutputs"))
            status = "aic.assembly.status.idle";
        base.setActive(working);
    }

    public record RecipeChoice(ItemStack module, String pool, GTRecipe recipe) {}

    public List<RecipeChoice> recipes(int moduleIndex, String filter) {
        List<ItemStack> modules = installedModules();
        if (modules.isEmpty()) return List.of();
        ItemStack module = modules.get(Math.floorMod(moduleIndex, modules.size()));
        AssemblyMachineCatalog.Configuration configuration = AssemblyMachineCatalog.resolve(module);
        List<RecipeChoice> result = new ArrayList<>();
        for (String pool : configuration.pools()) {
            RecipeMap<?> map = RecipeMap.ALL_RECIPE_MAPS.get(pool);
            if (map == null) continue;
            for (GTRecipe recipe : map.getAllRecipes()) {
                if (AssemblyWorkflow.ordinaryRecipe(recipe) && (filter.isEmpty() || AssemblyWorkflow.outputs(recipe)
                    .describe()
                    .toLowerCase(java.util.Locale.ROOT)
                    .contains(filter.toLowerCase(java.util.Locale.ROOT))))
                    result.add(new RecipeChoice(module, pool, recipe));
            }
        }
        return result;
    }

    public String packagingPreview(int profile, long quantity, int... choices) {
        try {
            ItemStack carrier = packaging.getStackInSlot(0);
            if (MTItemProcessingModule.isPacked(carrier)) return refundMaterials(carrier).describe();
            boolean debug = carrier != null && carrier.getItem() instanceof MTItemProcessingModule module
                && module.isDebugVariant();
            var configuration = debug ? AssemblyMachineCatalog.debugConfiguration(packaging.getStackInSlot(1), profile)
                : AssemblyMachineCatalog.configuration(packaging.getStackInSlot(1), profile, choices);
            AssemblyResources resources = new AssemblyResources();
            if (!debug) configuration = selectedParts(configuration, quantity, true);
            resources.addAll(configuration.materials(), quantity);
            String header = debug ? StatCollector.translateToLocal("aic.assembly.debugModule.structureBypass")
                : StatCollector.translateToLocalFormatted(
                    "aic.assembly.conditions.capacity",
                    configuration.heat(),
                    configuration.glassTier());
            return header + "\n" + resources.describe();
        } catch (RuntimeException invalid) {
            return StatCollector.translateToLocal("aic.assembly.pack.unsupported") + "\n" + invalid.getMessage();
        }
    }

    AssemblyMachineCatalog.Configuration selectedParts(AssemblyMachineCatalog.Configuration configuration,
        long quantity, boolean preview) {
        if (!AssemblyParts.flexible(configuration)) return configuration;
        AssemblyResources available = new AssemblyResources();
        for (int i = 1; i < 18; i++) {
            ItemStack stack = packaging.getStackInSlot(i);
            if (stack != null) available.add(AEItemStack.create(stack), stack.stackSize);
        }
        ItemStack disk = packaging.getStackInSlot(18);
        if (disk != null) {
            IMEInventory<IAEItemStack> cell = AEApi.instance()
                .registries()
                .cell()
                .getCellInventory(disk.copy(), null, StorageChannel.ITEMS);
            if (cell != null) available.addAll(cellContents(cell), 1);
        }
        try {
            return AssemblyParts.select(configuration, available, quantity);
        } catch (IllegalArgumentException missing) {
            if (preview) return configuration;
            throw missing;
        }
    }

    static AssemblyResources refundMaterials(ItemStack carrier) {
        if (!MTItemProcessingModule.isPacked(carrier)) throw new IllegalArgumentException("carrier");
        AssemblyResources paid = AssemblyResources.read(
            carrier.getTagCompound()
                .getCompoundTag("assembly")
                .getTagList("materials", 10));
        if (paid.isEmpty()) throw new IllegalArgumentException("materials");
        AssemblyResources refund = new AssemblyResources();
        refund.addAll(paid, MTItemProcessingModule.quantity(carrier));
        return refund;
    }

    public void packageModule(int profile, long quantity, boolean unload, int... choices) {
        try {
            ItemStack carrier = packaging.getStackInSlot(0);
            if (carrier == null || !(carrier.getItem() instanceof MTItemProcessingModule)
                || carrier.stackSize != 1
                || packaging.getStackInSlot(PACK_OUTPUT) != null) throw new IllegalArgumentException("carrier");
            ItemStack disk = packaging.getStackInSlot(18);
            ItemStack diskCopy = disk == null ? null : disk.copy();
            List<IAEItemStack> transfers = new ArrayList<>();
            ItemStack result;
            ItemStack[] after = new ItemStack[18];
            for (int i = 1; i < 18; i++) {
                ItemStack stack = packaging.getStackInSlot(i);
                after[i] = stack == null ? null : stack.copy();
            }
            if (unload) {
                if (!MTItemProcessingModule.isPacked(carrier) || diskCopy == null)
                    throw new IllegalArgumentException("unload");
                for (IAEStack<?> resource : refundMaterials(carrier).stacks()) {
                    if (!(resource instanceof IAEItemStack item)) throw new IllegalArgumentException("materials");
                    transfers.add(item);
                }
                result = ((MTItemProcessingModule) carrier.getItem()).blankStack();
            } else {
                if (MTItemProcessingModule.isPacked(carrier) || quantity <= 0)
                    throw new IllegalArgumentException("carrier");
                MTItemProcessingModule carrierItem = (MTItemProcessingModule) carrier.getItem();
                boolean debug = carrierItem.isDebugVariant();
                var configuration = debug
                    ? AssemblyMachineCatalog.debugConfiguration(packaging.getStackInSlot(1), profile)
                    : AssemblyMachineCatalog.configuration(packaging.getStackInSlot(1), profile, choices);
                AssemblyResources required = new AssemblyResources();
                if (!debug) configuration = selectedParts(configuration, quantity, false);
                required.addAll(configuration.materials(), quantity);
                for (IAEStack<?> resource : required.stacks()) {
                    long left = resource.getStackSize();
                    for (int i = 1; i < 18; i++) {
                        ItemStack stack = after[i];
                        if (stack == null || !AEItemStack.create(stack)
                            .equals(resource)) continue;
                        int take = (int) Math.min(left, stack.stackSize);
                        stack.stackSize -= take;
                        left -= take;
                        if (stack.stackSize == 0) after[i] = null;
                    }
                    if (left > 0) {
                        if (diskCopy == null || !(resource instanceof IAEItemStack item))
                            throw new IllegalArgumentException("materials");
                        transfers.add(
                            item.copy()
                                .setStackSize(left));
                    }
                }
                result = MTItemProcessingModule.create(configuration, quantity, debug);
            }
            // A copy of a UUID-backed disk still opens the live world inventory. Stage every local slot and
            // construct the output before committing the entire disk bill in one operation.
            if (diskCopy != null) applyPackagingBill(diskCopy, transfers, unload);
            for (int i = 1; i < 18; i++) packaging.setStackInSlot(i, after[i]);
            packaging.setStackInSlot(0, null);
            packaging.setStackInSlot(18, diskCopy);
            packaging.setStackInSlot(PACK_OUTPUT, result);
            status = "aic.assembly.status.packaged";
            markDirty();
        } catch (RuntimeException invalid) {
            status = switch (String.valueOf(invalid.getMessage())) {
                case "materials" -> "aic.assembly.status.missingMaterials";
                case "disk", "unload" -> "aic.assembly.status.invalidDisk";
                case "full" -> "aic.assembly.status.diskFull";
                default -> "aic.assembly.status.packfailed";
            };
        }
    }

    private static void applyPackagingBill(ItemStack disk, List<IAEItemStack> transfers, boolean refund) {
        if (disk.stackSize != 1) throw new IllegalArgumentException("disk");
        if (MTDiskTransaction.supports(disk)) {
            if (!MTDiskTransaction
                .apply(disk, refund ? List.of() : transfers, refund ? transfers : List.of(), Actionable.MODULATE))
                throw new IllegalArgumentException(refund ? "full" : "materials");
            return;
        }

        // Conventional cells store the inventory on the copied stack. Validate the entire bill first and
        // verify what was retained afterwards, including for cells with filtering or void upgrades.
        IMEInventory<IAEItemStack> cell = AEApi.instance()
            .registries()
            .cell()
            .getCellInventory(disk, null, StorageChannel.ITEMS);
        if (cell == null) throw new IllegalArgumentException("disk");
        if (transfers.isEmpty()) return;
        AssemblyResources expected = cellContents(cell);
        for (IAEItemStack item : transfers) {
            if (!refund && expected.amount(item) < item.getStackSize()) throw new IllegalArgumentException("materials");
            expected.add(item, refund ? item.getStackSize() : -item.getStackSize());
        }
        for (IAEItemStack item : transfers) {
            if (refund) {
                if (cell.injectItems(item.copy(), Actionable.MODULATE, null) != null)
                    throw new IllegalArgumentException("full");
            } else {
                IAEItemStack taken = cell.extractItems(item.copy(), Actionable.MODULATE, null);
                if (taken == null || !taken.equals(item) || taken.getStackSize() != item.getStackSize())
                    throw new IllegalArgumentException("materials");
            }
        }
        if (!expected.same(cellContents(cell))) throw new IllegalArgumentException(refund ? "full" : "disk");
    }

    public void refundQueued() {
        try {
            for (MTAssemblyUplinkHatch hatch : uplinks) {
                if (hatch.isValid() && hatch.belongsTo(this)) hatch.refundQueued();
            }
        } catch (ArithmeticException overflow) {
            status = "aic.assembly.status.overflow";
        }
    }

    private static AssemblyResources cellContents(IMEInventory<IAEItemStack> cell) {
        AssemblyResources contents = new AssemblyResources();
        for (IAEItemStack stack : cell.getAvailableItems(
            AEApi.instance()
                .storage()
                .createItemList())) {
            if (stack.getStackSize() < 0) throw new IllegalArgumentException("Invalid cell count");
            contents.add(stack, stack.getStackSize());
        }
        return contents;
    }

    private void writeState(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        for (AssemblyWorkflow workflow : workflows) list.appendTag(workflow.write());
        tag.setTag("assemblyWorkflows", list);
        tag.setTag("assemblyPackaging", packaging.serializeNBT());
        tag.setTag("assemblyPatternInventory", patternInventory.serializeNBT());
        tag.setInteger("assemblyBusWorkflow", busWorkflow);
        tag.setLong("assemblyBusParallel", busParallel);
        tag.setBoolean("assemblyAutoEncode", autoEncode);
        tag.setTag("assemblyUpkeepCredits", upkeep.write());
        tag.setTag("assemblyBusDemand", busDemand.write());
        tag.setTag("assemblyBusWear", busWear.write());
        tag.setTag("assemblyBusRunning", busRunning.write());
        tag.setTag("assemblyBusPending", busPending.write());
        tag.setInteger("assemblyBusTicks", busRemainingTicks);
        tag.setInteger("assemblyBusTotalTicks", busTotalTicks);
        tag.setLong("assemblyBusRunningCount", busRunningCount);
        tag.setString("assemblyBusRunningName", busRunningName);
        tag.setString("assemblyBusPaidEnergy", busPaidEnergy);
        tag.setInteger("assemblyBusRunningSlot", busRunningSlot);
        tag.setTag("assemblyBusRunningMachine", busRunningMachine);
        tag.setTag("assemblyBusRunningPreview", busRunningPreview);
        NBTTagList selectors = new NBTTagList();
        for (int i = 0; i < WORKFLOW_COUNT; i++) {
            NBTTagCompound selector = new NBTTagCompound();
            selector.setString("items", itemSelectors[i]);
            selector.setString("fluids", fluidSelectors[i]);
            selectors.appendTag(selector);
        }
        tag.setTag("assemblyOutputSelectors", selectors);
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        writeState(tag);
    }

    @Override
    public void setItemNBT(NBTTagCompound tag) {
        super.setItemNBT(tag);
        writeState(tag);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        NBTTagList list = tag.getTagList("assemblyWorkflows", 10);
        initializeWorkflows();
        for (int i = 0; i < Math.min(WORKFLOW_COUNT, list.tagCount()); i++) {
            workflows[i] = AssemblyWorkflow.read(list.getCompoundTagAt(i));
            // Editable controller programs adopt the new rule; accepted hatch snapshots keep their saved policy.
            workflows[i].omitReusableInputs = true;
            workflows[i].netSettlement = true;
        }
        packaging.deserializeNBT(tag.getCompoundTag("assemblyPackaging"));
        patternInventory.deserializeNBT(tag.getCompoundTag("assemblyPatternInventory"));
        busWorkflow = Math.clamp(tag.getInteger("assemblyBusWorkflow"), 0, WORKFLOW_COUNT - 1);
        busParallel = tag.hasKey("assemblyBusParallel")
            ? Math.clamp(tag.getLong("assemblyBusParallel"), 1, Integer.MAX_VALUE)
            : Integer.MAX_VALUE;
        autoEncode = tag.getBoolean("assemblyAutoEncode");
        upkeep.load(tag.getTagList("assemblyUpkeepCredits", 10));
        busDemand = AssemblyUpkeep.Demand.read(tag.getTagList("assemblyBusDemand", 10));
        busWear = AssemblyRun.Completion.read(tag.getTagList("assemblyBusWear", 10));
        busRunning = AssemblyResources.read(tag.getTagList("assemblyBusRunning", 10));
        busPending = AssemblyResources.read(tag.getTagList("assemblyBusPending", 10));
        busRemainingTicks = Math.max(0, tag.getInteger("assemblyBusTicks"));
        busTotalTicks = Math.max(busRemainingTicks, tag.getInteger("assemblyBusTotalTicks"));
        busRunningCount = tag.getLong("assemblyBusRunningCount");
        busRunningName = tag.getString("assemblyBusRunningName");
        busPaidEnergy = tag.hasKey("assemblyBusPaidEnergy") ? tag.getString("assemblyBusPaidEnergy") : "0";
        busRunningSlot = tag.hasKey("assemblyBusRunningSlot")
            ? Math.clamp(tag.getInteger("assemblyBusRunningSlot"), 0, WORKFLOW_COUNT - 1)
            : busWorkflow;
        busRunningMachine = tag.getCompoundTag("assemblyBusRunningMachine");
        busRunningPreview = tag.getCompoundTag("assemblyBusRunningPreview");
        boardTick = Long.MIN_VALUE;
        NBTTagList selectors = tag.getTagList("assemblyOutputSelectors", 10);
        for (int i = 0; i < Math.min(WORKFLOW_COUNT, selectors.tagCount()); i++) {
            setOutputSelector(
                i,
                false,
                selectors.getCompoundTagAt(i)
                    .getString("items"));
            setOutputSelector(
                i,
                true,
                selectors.getCompoundTagAt(i)
                    .getString("fluids"));
        }
        revision++;
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        return new MultiblockTooltipBuilder()
            .addMachineType(StatCollector.translateToLocal("machine.aic.assembly.name"))
            .addInfo(StatCollector.translateToLocal("aic.assembly.tooltip.1"))
            .addInfo(StatCollector.translateToLocal("aic.assembly.tooltip.2"))
            .addInfo(StatCollector.translateToLocal("aic.assembly.tooltip.3"))
            .addInfo(StatCollector.translateToLocal("aic.assembly.tooltip.4"))
            .addInfo(StatCollector.translateToLocal("machine.aic.module.requirements"))
            .addStructureInfo(StatCollector.translateToLocal("machine.aic.module.structure"))
            .addStructureInfo(StatCollector.translateToLocal("aic.assembly.structure.hatches"))
            .toolTipFinisher();
    }
}
