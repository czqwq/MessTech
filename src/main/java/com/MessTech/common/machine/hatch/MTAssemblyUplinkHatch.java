package com.MessTech.common.machine.hatch;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.MessTech.common.items.MTItemAssemblyPattern;
import com.MessTech.common.machine.AIC.MTAICAssemblyModule;
import com.MessTech.common.machine.AIC.assembly.AssemblyCraftingMedium;
import com.MessTech.common.machine.AIC.assembly.AssemblyResources;
import com.MessTech.common.machine.AIC.assembly.AssemblyRun;
import com.MessTech.common.machine.AIC.assembly.AssemblyStoredMaterials;
import com.MessTech.common.machine.AIC.assembly.AssemblyUpkeep;
import com.MessTech.common.machine.AIC.assembly.AssemblyWorkflow;
import com.MessTech.common.pattern.MachinePatternMedium;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.TextWidget;

import appeng.api.config.Actionable;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingMedium;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.events.MENetworkCraftingPatternChange;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.util.AECableType;
import appeng.api.util.DimensionalCoord;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.util.inv.MEInventoryCrafting;
import appeng.util.item.AEItemStack;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.render.TextureFactory;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;

/** AE crafting medium. Materials, paid running work and undelivered outputs belong to the accepting hatch. */
public final class MTAssemblyUplinkHatch extends MTEHatchInputBus
    implements ICraftingProvider, IGridProxyable, MachinePatternMedium.Bulk {

    private static IIconContainer overlay;

    @Override
    @cpw.mods.fml.relauncher.SideOnly(cpw.mods.fml.relauncher.Side.CLIENT)
    public void registerIcons(net.minecraft.client.renderer.texture.IIconRegister register) {
        overlay = Textures.BlockIcons.custom("messtech", "AIC/assembly_uplink");
        super.registerIcons(register);
    }

    public static final int CYCLE_TICKS = 100;
    private AENetworkProxy proxy;
    private ICraftingMedium craftingMedium;
    private MTAICAssemblyModule controller;
    private UUID identity = UUID.randomUUID();
    private final Map<ICraftingPatternDetails, Advertisement> advertised = new LinkedHashMap<>();
    private final List<Job> jobs = new ArrayList<>();
    private AssemblyResources pending = new AssemblyResources();
    private AssemblyResources running = new AssemblyResources();
    private int remainingTicks;
    private AssemblyUpkeep.Demand upkeep = new AssemblyUpkeep.Demand();
    private AssemblyRun.Completion completion = new AssemblyRun.Completion();

    public AssemblyUpkeep.Demand upkeep() {
        return upkeep;
    }

    public boolean advancing() {
        return remainingTicks > 1 || remainingTicks == 1 && pending.isEmpty() && controller.canFinish(completion);
    }

    private int totalTicks;
    private String runningName = "";
    private String paidEnergy = "0";

    public String paidEnergy() {
        return paidEnergy;
    }

    private long runningCount;
    private String runningJobId = "legacy";
    private int runningSlot = -1;
    private NBTTagCompound runningMachine = new NBTTagCompound();
    private NBTTagCompound runningPreview = new NBTTagCompound();
    private long receivedDirtyTick = Long.MIN_VALUE;
    private long bulkAcceptedCalls;
    private long bulkAcceptedBatches;
    private boolean patternsDirty = true;
    private long revision = -1;
    private boolean wasAvailable;

    /** Immutable per-publication data. Large workflow NBT is compared only when controller policy changes. */
    private static final class Advertisement {

        final int slot;
        final NBTTagCompound snapshot;
        final AssemblyWorkflow workflow;
        final AssemblyWorkflow.Compiled compiled;
        final AssemblyResources declaredOutputs;
        final long maximumQueued;
        long checkedRevision = Long.MIN_VALUE;
        boolean valid;
        Job queued;

        Advertisement(int slot, AssemblyWorkflow workflow, MTAICAssemblyModule controller) {
            this.slot = slot;
            snapshot = workflow.write();
            this.workflow = AssemblyWorkflow.read(snapshot);
            compiled = this.workflow.compile();
            declaredOutputs = controller.declaredOutputs(slot, compiled);
            maximumQueued = Math.min(
                compiled.inputs()
                    .maximumMultiplier(),
                compiled.outputs()
                    .maximumMultiplier());
        }

        boolean valid(MTAICAssemblyModule controller) {
            if (checkedRevision != controller.revision()) {
                checkedRevision = controller.revision();
                valid = false;
                AssemblyWorkflow current = controller.workflow(slot);
                valid = current.published && current.write()
                    .equals(snapshot)
                    && controller.hasModules(compiled)
                    && controller.hasRecipeEnvironment(compiled)
                    && compiled.voltage() <= controller.getProcessingVoltage()
                    && declaredOutputs.same(controller.declaredOutputs(slot, compiled));
            }
            return valid;
        }
    }

    public static final class Job {

        public final AssemblyWorkflow workflow;
        public final AssemblyResources inputs;
        public final AssemblyResources outputs;
        private final NBTTagCompound snapshot;
        private final String id;
        private final int slot;
        private boolean queued;
        public long count;

        private Job(AssemblyWorkflow workflow, long count, int slot) {
            this.snapshot = workflow.write();
            this.workflow = AssemblyWorkflow.read(snapshot);
            this.id = UUID.randomUUID()
                .toString();
            this.slot = slot;
            var compiled = this.workflow.compile();
            this.inputs = compiled.inputs();
            this.outputs = compiled.outputs();
            this.count = count;
        }

        private Job(NBTTagCompound tag) {
            workflow = AssemblyWorkflow.read(tag);
            snapshot = workflow.write();
            id = tag.hasKey("assemblyJobId") ? tag.getString("assemblyJobId")
                : UUID.randomUUID()
                    .toString();
            slot = tag.hasKey("assemblyWorkflowSlot") ? tag.getInteger("assemblyWorkflowSlot") : -1;
            queued = true;
            inputs = AssemblyResources.read(tag.getTagList("paidInputs", 10));
            outputs = AssemblyResources.read(tag.getTagList("promisedOutputs", 10));
            count = tag.getLong("queued");
        }

        public AssemblyWorkflow.Compiled resolve() {
            try {
                var compiled = workflow.compile();
                return sameResources(compiled) ? compiled : null;
            } catch (RuntimeException changedRecipe) {
                return null;
            }
        }

        private boolean sameResources(AssemblyWorkflow.Compiled compiled) {
            return inputs.same(compiled.inputs()) && outputs.same(compiled.outputs());
        }
    }

    public MTAssemblyUplinkHatch(int id, String name, String regional) {
        super(id, name, regional, 3, 0, new String[] { StatCollector.translateToLocal("aic.assembly.uplink.help") });
        disableSort = true;
        disableFilter = true;
    }

    private MTAssemblyUplinkHatch(String name, String[] description, ITexture[][][] textures) {
        super(name, 3, 0, description, textures);
        disableSort = true;
        disableFilter = true;
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTAssemblyUplinkHatch(mName, mDescriptionArray, mTextures);
    }

    @Override
    public int getCircuitSlot() {
        return -1;
    }

    @Override
    public boolean allowSelectCircuit() {
        return false;
    }

    @Override
    public String[] getDescription() {
        return new String[] { StatCollector.translateToLocal("aic.assembly.uplink.help") };
    }

    @Override
    public boolean isItemValidForSlot(int slot, ItemStack stack) {
        return false;
    }

    @Override
    public boolean allowPutStack(IGregTechTileEntity base, int slot, ForgeDirection side, ItemStack stack) {
        return false;
    }

    @Override
    public ModularPanel buildUI(PosGuiData data, PanelSyncManager sync, UISettings settings) {
        StringSyncValue state = new StringSyncValue(
            () -> "",
            null,
            () -> StatCollector
                .translateToLocalFormatted(
                    "aic.assembly.uplink.state",
                    jobs.size(),
                    remainingTicks,
                    pending.stacks()
                        .size(),
                    running.stacks()
                        .size())
                .replace("\\n", "\n"),
            null);
        sync.syncValue("uplinkState", state);
        StringSyncValue materials = new StringSyncValue(() -> "", null, this::storedMaterialText, null);
        sync.syncValue("uplinkMaterials", materials);
        return new ModularPanel("assemblyUplink").size(260, 210)
            .child(
                new TextWidget<>(IKey.lang("machine.aic.assemblyuplink.name")).pos(10, 10)
                    .size(240, 14))
            .child(
                new TextWidget<>(IKey.dynamic(state::getStringValue)).pos(10, 34)
                    .size(240, 50)
                    .textAlign(Alignment.TopLeft))
            .child(
                new ListWidget<>().pos(10, 90)
                    .size(240, 108)
                    .child(
                        new TextWidget<>(IKey.dynamic(materials::getStringValue)).width(228)
                            .textAlign(Alignment.TopLeft)));
    }

    public int remainingTicks() {
        return remainingTicks;
    }

    public int totalTicks() {
        return totalTicks;
    }

    public boolean hasPendingOutputs() {
        return !pending.isEmpty();
    }

    public String runningName() {
        return runningName;
    }

    public long runningCount() {
        return runningCount;
    }

    private NBTTagList queuedMaterials() {
        AssemblyStoredMaterials materials = new AssemblyStoredMaterials();
        for (Job job : jobs) materials.add(job.inputs, job.count);
        return materials.write();
    }

    private static NBTTagList materialList(AssemblyResources resources) {
        AssemblyStoredMaterials materials = new AssemblyStoredMaterials();
        materials.add(resources, 1);
        return materials.write();
    }

    private String storedMaterialText() {
        List<String> lines = new ArrayList<>();
        if (bulkAcceptedCalls > 0) lines.add(
            StatCollector.translateToLocalFormatted(
                "aic.assembly.uplink.bulkAccepted",
                String.format("%,d", bulkAcceptedBatches),
                String.format("%,d", bulkAcceptedCalls)));
        appendMaterials(lines, "queued", queuedMaterials());
        appendMaterials(lines, "running", materialList(running));
        appendMaterials(lines, "pending", materialList(pending));
        String text = String.join("\n", lines);
        return text.substring(0, Math.min(30000, text.length()));
    }

    private static void appendMaterials(List<String> lines, String group, NBTTagList materials) {
        if (materials.tagCount() == 0) return;
        lines.add(StatCollector.translateToLocal("aic.assembly.materials." + group));
        lines.addAll(AssemblyStoredMaterials.lines(materials));
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        tag.setTag("assemblyQueued", queuedMaterials());
        tag.setTag("assemblyRunning", materialList(running));
        tag.setTag("assemblyPending", materialList(pending));
        tag.setInteger("assemblyRemaining", remainingTicks);
        tag.setInteger("assemblyTotal", totalTicks);
        tag.setLong("assemblyBulkCalls", bulkAcceptedCalls);
        tag.setLong("assemblyBulkBatches", bulkAcceptedBatches);
    }

    @Override
    public void getWailaBody(ItemStack item, List<String> lines, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        super.getWailaBody(item, lines, accessor, config);
        NBTTagCompound tag = accessor.getNBTData();
        if (tag.getLong("assemblyBulkCalls") > 0) lines.add(
            StatCollector.translateToLocalFormatted(
                "aic.assembly.uplink.bulkAccepted",
                String.format("%,d", tag.getLong("assemblyBulkBatches")),
                String.format("%,d", tag.getLong("assemblyBulkCalls"))));
        int remaining = tag.getInteger("assemblyRemaining");
        if (remaining > 0) lines.add(
            StatCollector.translateToLocalFormatted(
                "aic.assembly.gui.progress",
                tag.getInteger("assemblyTotal") - remaining,
                tag.getInteger("assemblyTotal")));
        appendMaterials(lines, "queued", tag.getTagList("assemblyQueued", 10));
        appendMaterials(lines, "running", tag.getTagList("assemblyRunning", 10));
        appendMaterials(lines, "pending", tag.getTagList("assemblyPending", 10));
    }

    public void bind(MTAICAssemblyModule machine) {
        if (controller == machine) return;
        controller = machine;
        advertised.clear();
        patternsDirty = true;
    }

    public boolean belongsTo(MTAICAssemblyModule machine) {
        return controller == machine;
    }

    public void unbind(MTAICAssemblyModule machine) {
        if (controller == machine) bind(null);
    }

    private boolean available() {
        return controller != null && controller.ready() && getProxy().isActive();
    }

    @Override
    public void provideCrafting(ICraftingProviderHelper helper) {
        advertised.clear();
        if (!available()) return;
        for (int i = 0; i < MTAICAssemblyModule.WORKFLOW_COUNT; i++) {
            AssemblyWorkflow workflow = controller.workflow(i);
            if (!workflow.published) continue;
            try {
                Advertisement offer = new Advertisement(i, workflow, controller);
                AssemblyWorkflow.Compiled compiled = offer.compiled;
                if (compiled.inputs()
                    .isEmpty()
                    || compiled.outputs()
                        .isEmpty()
                    || !controller.hasModules(compiled)
                    || !controller.hasRecipeEnvironment(compiled)
                    || compiled.voltage() > controller.getProcessingVoltage()) continue;
                NBTTagCompound tag = new NBTTagCompound();
                tag.setString("hatch", identity.toString());
                tag.setInteger("slot", i);
                tag.setTag("workflow", offer.snapshot);
                ItemStack pattern = MTItemAssemblyPattern.create(tag, compiled.inputs(), offer.declaredOutputs);
                ICraftingPatternDetails details = ((MTItemAssemblyPattern) pattern.getItem())
                    .getPatternForItem(pattern, getBaseMetaTileEntity().getWorld());
                if (details == null) continue;
                offer.checkedRevision = controller.revision();
                offer.valid = true;
                advertised.put(details, offer);
                if (craftingMedium == null) craftingMedium = AssemblyCraftingMedium.create(this);
                helper.addCraftingOption(craftingMedium, details);
            } catch (RuntimeException invalid) {
                // Invalid or removed native recipes stay visible in the editor for repair.
            }
        }
    }

    @Override
    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
        if (!available() || !controller.dispatchBudgetAvailable()) return false;
        Advertisement offer = advertised.get(details);
        if (offer == null) return false;
        try {
            if (!offer.valid(controller)) return false;
            // Ordinary AE advances its task by exactly ONE pattern on true. Bulk has a separate count contract.
            return providedResources(table).same(offer.compiled.inputs()) && enqueue(offer, 1) == 1;
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    /**
     * The table is a single-pattern prototype. The local CPU adapter includes the first batch in maxTodo; ProgHatches
     * calls after an ordinary push and requests only extra batches. Each caller accounts for exactly this call's
     * result.
     */
    @Override
    public int[] pushPatternMulti(ICraftingPatternDetails details, InventoryCrafting table, int maxTodo) {
        if (maxTodo <= 0 || !available() || !controller.dispatchBudgetAvailable()) return new int[] { 0 };
        Advertisement offer = advertised.get(details);
        if (offer == null) return new int[] { 0 };
        try {
            if (!offer.valid(controller) || !providedResources(table).same(offer.compiled.inputs()))
                return new int[] { 0 };
            int accepted = (int) enqueue(offer, maxTodo);
            if (accepted > 0) {
                if (bulkAcceptedCalls < Long.MAX_VALUE) bulkAcceptedCalls++;
                bulkAcceptedBatches += Math.min(Long.MAX_VALUE - bulkAcceptedBatches, accepted);
            }
            return new int[] { accepted };
        } catch (RuntimeException invalid) {
            return new int[] { 0 };
        }
    }

    @Override
    public long batchInputLimit() {
        return Long.MAX_VALUE;
    }

    private static AssemblyResources providedResources(InventoryCrafting table) {
        AssemblyResources provided = new AssemblyResources();
        for (int i = 0; i < table.getSizeInventory(); i++) {
            IAEStack<?> stack = table instanceof MEInventoryCrafting crafting ? crafting.getAEStackInSlot(i)
                : AEItemStack.create(table.getStackInSlot(i));
            if (stack != null) provided.add(stack, stack.getStackSize());
        }
        return provided;
    }

    private long enqueue(Advertisement offer, long requested) {
        if (offer.queued == null) {
            // Reattach to saved work once after a publication refresh; subsequent pushes only update a counter.
            for (Job job : jobs) {
                // Accounting can change while the native recipe fingerprint stays the same. Keep old refunds intact.
                if (!job.snapshot.equals(offer.snapshot) || !job.sameResources(offer.compiled)) continue;
                offer.queued = job;
                break;
            }
            if (offer.queued == null) offer.queued = new Job(offer.workflow, 0, offer.slot);
        }
        Job job = offer.queued;
        long capacity = offer.maximumQueued - job.count;
        if (requested <= 0 || capacity <= 0) return 0;
        long accepted = Math.min(requested, capacity);
        if (!job.queued) {
            if (jobs.size() >= MTAICAssemblyModule.WORKFLOW_COUNT) return 0;
            jobs.add(job);
            job.queued = true;
        }
        job.count += accepted; // Bounded by both input and output long capacities.
        controller.recordAcceptedDispatch(accepted);
        long tick = getBaseMetaTileEntity().getWorld()
            .getTotalWorldTime();
        if (receivedDirtyTick != tick) {
            receivedDirtyTick = tick;
            markDirty();
        }
        return accepted;
    }

    @Override
    public boolean isBusy() {
        return !available() || !controller.dispatchBudgetAvailable();
    }

    public List<Job> jobs() {
        return List.copyOf(jobs);
    }

    /** Topology and counters are separate so GUI progress updates do not rebuild or reset its scroll list. */
    public void appendProcessingRows(NBTTagList rows, NBTTagCompound entries, int sourceIndex, boolean enabled) {
        String prefix = identity + "/";
        if (remainingTicks > 0 || !pending.isEmpty()) {
            String key = prefix + runningJobId;
            rows.appendTag(processingRow(key, runningName, sourceIndex, runningSlot, runningMachine, runningPreview));
            NBTTagCompound metric = new NBTTagCompound();
            metric.setLong("batch", runningCount);
            metric.setInteger("total", totalTicks);
            metric.setInteger("progress", Math.max(0, totalTicks - remainingTicks));
            metric.setInteger("state", remainingTicks > 0 ? (enabled ? 1 : 3) : 2);
            entries.setTag(key, metric);
        }
        for (Job job : jobs) {
            String key = prefix + job.id;
            NBTTagCompound metric;
            if (entries.hasKey(key)) metric = entries.getCompoundTag(key);
            else {
                rows.appendTag(
                    processingRow(
                        key,
                        job.workflow.name,
                        sourceIndex,
                        job.slot,
                        MTAICAssemblyModule.workflowMachine(job.workflow),
                        MTAICAssemblyModule.outputPreview(job.outputs)));
                metric = new NBTTagCompound();
                metric.setInteger("state", 0);
                entries.setTag(key, metric);
            }
            metric.setLong("queued", job.count);
        }
    }

    private static NBTTagCompound processingRow(String key, String name, int sourceIndex, int workflowSlot,
        NBTTagCompound machine, NBTTagCompound preview) {
        NBTTagCompound row = new NBTTagCompound();
        row.setString("id", key);
        row.setString("name", name);
        row.setInteger("source", 1);
        row.setInteger("index", sourceIndex);
        if (workflowSlot >= 0) row.setInteger("workflowSlot", workflowSlot);
        row.setTag("machine", machine);
        row.setTag("preview", preview);
        return row;
    }

    public boolean canStart() {
        return remainingTicks == 0 && pending.isEmpty() && running.isEmpty();
    }

    public void start(Job job, long count, int ticks, String energy, AssemblyUpkeep.Demand demand,
        AssemblyRun.Completion wear) {
        paidEnergy = energy;
        upkeep = demand;
        completion = wear;
        running = new AssemblyResources();
        running.addAll(job.outputs, count);
        remainingTicks = ticks;
        totalTicks = ticks;
        runningName = job.workflow.name;
        runningCount = count;
        runningJobId = job.id;
        runningSlot = job.slot;
        runningMachine = MTAICAssemblyModule.workflowMachine(job.workflow);
        runningPreview = MTAICAssemblyModule.outputPreview(job.outputs);
        job.count -= count;
        if (job.count == 0) {
            jobs.remove(job);
            job.queued = false;
        }
        markDirty();
    }

    /** Advance only while the bound AIC module is formed, connected and enabled. */
    public void advance() {
        if (remainingTicks <= 0) return;
        if (remainingTicks == 1 && (!pending.isEmpty() || !controller.finishWear(completion))) return;
        remainingTicks--;
        if (remainingTicks == 0) {
            pending = running;
            running = new AssemblyResources();
        }
        markDirty();
    }

    public void refundQueued() {
        // Calculate the entire refund before changing anything. Overflow leaves the queue intact.
        AssemblyResources refund = pending.copy();
        for (Job job : jobs) refund.addAll(job.inputs, job.count);
        pending = refund;
        for (Job job : jobs) {
            job.count = 0;
            job.queued = false;
        }
        jobs.clear();
        markDirty();
    }

    private void export() {
        if (pending.isEmpty() || !getProxy().isActive()) return;
        try {
            MachineSource source = new MachineSource((IActionHost) getBaseMetaTileEntity());
            var items = getProxy().getStorage()
                .getItemInventory();
            var fluids = getProxy().getStorage()
                .getFluidInventory();
            for (IAEStack<?> stack : pending.stacks()) {
                IAEStack<?> rejected = stack instanceof IAEItemStack item
                    ? items.injectItems(item.copy(), Actionable.MODULATE, source)
                    : fluids.injectItems(((IAEFluidStack) stack).copy(), Actionable.MODULATE, source);
                long accepted = stack.getStackSize() - (rejected == null ? 0 : rejected.getStackSize());
                pending.add(stack, -accepted);
                markDirty();
            }
        } catch (GridAccessException offline) {
            // Retry when the network returns. No material has been removed locally on this path.
        }
    }

    @Override
    public void onPostTick(IGregTechTileEntity base, long tick) {
        super.onPostTick(base, tick);
        if (!base.isServerSide()) return;
        boolean available = available();
        long currentRevision = controller == null ? -1 : controller.revision();
        if (currentRevision != revision || available != wasAvailable) patternsDirty = true;
        revision = currentRevision;
        wasAvailable = available;
        if (tick % 20 == 0) {
            export();
            if (patternsDirty && getProxy().isReady()) {
                try {
                    getProxy().getGrid()
                        .postEvent(new MENetworkCraftingPatternChange(this, getProxy().getNode()));
                    patternsDirty = false;
                } catch (GridAccessException offline) { /* retry */ }
            }
        }
        base.setActive(available);
    }

    private void writeState(NBTTagCompound tag) {
        tag.setString("assemblyIdentity", identity.toString());
        tag.setTag("assemblyPending", pending.write());
        tag.setTag("assemblyRunning", running.write());
        tag.setString("assemblyPaidEnergy", paidEnergy);
        tag.setTag("assemblyUpkeep", upkeep.write());
        tag.setTag("assemblyWear", completion.write());
        tag.setInteger("assemblyTicks", remainingTicks);
        tag.setInteger("assemblyTotalTicks", totalTicks);
        tag.setString("assemblyRunningName", runningName);
        tag.setLong("assemblyRunningCount", runningCount);
        tag.setString("assemblyRunningJobId", runningJobId);
        tag.setInteger("assemblyRunningWorkflowSlot", runningSlot);
        tag.setTag("assemblyRunningMachine", runningMachine);
        tag.setTag("assemblyRunningPreview", runningPreview);
        NBTTagList list = new NBTTagList();
        for (Job job : jobs) {
            NBTTagCompound entry = (NBTTagCompound) job.snapshot.copy();
            entry.setString("assemblyJobId", job.id);
            entry.setInteger("assemblyWorkflowSlot", job.slot);
            entry.setLong("queued", job.count);
            entry.setTag("paidInputs", job.inputs.write());
            entry.setTag("promisedOutputs", job.outputs.write());
            list.appendTag(entry);
        }
        tag.setTag("assemblyJobs", list);
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        getProxy().writeToNBT(tag);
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
        disableSort = true;
        disableFilter = true;
        getProxy().readFromNBT(tag);
        if (tag.hasKey("assemblyIdentity")) identity = UUID.fromString(tag.getString("assemblyIdentity"));
        pending = AssemblyResources.read(tag.getTagList("assemblyPending", 10));
        running = AssemblyResources.read(tag.getTagList("assemblyRunning", 10));
        paidEnergy = tag.hasKey("assemblyPaidEnergy") ? tag.getString("assemblyPaidEnergy") : "0";
        upkeep = AssemblyUpkeep.Demand.read(tag.getTagList("assemblyUpkeep", 10));
        completion = AssemblyRun.Completion.read(tag.getTagList("assemblyWear", 10));
        remainingTicks = Math.max(0, tag.getInteger("assemblyTicks"));
        totalTicks = Math.max(remainingTicks, tag.getInteger("assemblyTotalTicks"));
        runningName = tag.getString("assemblyRunningName");
        runningCount = tag.getLong("assemblyRunningCount");
        runningJobId = tag.hasKey("assemblyRunningJobId") ? tag.getString("assemblyRunningJobId") : "legacy";
        runningSlot = tag.hasKey("assemblyRunningWorkflowSlot") ? tag.getInteger("assemblyRunningWorkflowSlot") : -1;
        runningMachine = tag.getCompoundTag("assemblyRunningMachine");
        runningPreview = tag.getCompoundTag("assemblyRunningPreview");
        bulkAcceptedCalls = 0;
        bulkAcceptedBatches = 0;
        advertised.clear();
        jobs.clear();
        NBTTagList list = tag.getTagList("assemblyJobs", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            if (entry.getLong("queued") > 0) jobs.add(new Job(entry));
        }
        patternsDirty = true;
    }

    @Override
    public AENetworkProxy getProxy() {
        if (proxy == null) {
            proxy = new AENetworkProxy(this, "proxy", getStackForm(1), true);
            proxy.setFlags(GridFlags.REQUIRE_CHANNEL);
            proxy.setValidSides(EnumSet.of(getBaseMetaTileEntity().getFrontFacing()));
        }
        return proxy;
    }

    @Override
    public void onFirstTick(IGregTechTileEntity base) {
        super.onFirstTick(base);
        getProxy().onReady();
    }

    @Override
    public void onFacingChange() {
        if (proxy != null) proxy.setValidSides(EnumSet.of(getBaseMetaTileEntity().getFrontFacing()));
    }

    @Override
    public AECableType getCableConnectionType(ForgeDirection side) {
        return isOutputFacing(side) ? AECableType.SMART : AECableType.NONE;
    }

    @Override
    public IGridNode getGridNode(ForgeDirection side) {
        return getProxy().getNode();
    }

    @Override
    public void gridChanged() {
        patternsDirty = true;
    }

    @Override
    public void securityBreak() {}

    @Override
    public DimensionalCoord getLocation() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        return new DimensionalCoord(base.getWorld(), base.getXCoord(), base.getYCoord(), base.getZCoord());
    }

    @Override
    public ITexture[] getTexturesActive(ITexture base) {
        return new ITexture[] { base, TextureFactory.of(overlay) };
    }

    @Override
    public ITexture[] getTexturesInactive(ITexture base) {
        return getTexturesActive(base);
    }
}
