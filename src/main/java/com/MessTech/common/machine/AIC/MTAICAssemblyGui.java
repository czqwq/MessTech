package com.MessTech.common.machine.AIC;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.FluidStack;

import com.MessTech.common.items.MTItemProcessingModule;
import com.MessTech.common.machine.AIC.assembly.AssemblyMachineCatalog;
import com.MessTech.common.machine.AIC.assembly.AssemblyPatternEncoding;
import com.MessTech.common.machine.AIC.assembly.AssemblyRecipeConditions;
import com.MessTech.common.machine.AIC.assembly.AssemblyResources;
import com.MessTech.common.machine.AIC.assembly.AssemblyWorkflow;
import com.MessTech.common.machine.AIC.assembly.AssemblyWorkflowTransfer;
import com.MessTech.common.nei.AssemblyRecipeImport;
import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.drawable.GuiTextures;
import com.cleanroommc.modularui.drawable.UITexture;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.RichTooltip;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.screen.viewport.GuiContext;
import com.cleanroommc.modularui.theme.WidgetTheme;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.utils.GlStateManager;
import com.cleanroommc.modularui.utils.item.IItemHandler;
import com.cleanroommc.modularui.utils.serialization.ByteBufAdapters;
import com.cleanroommc.modularui.value.sync.DynamicLinkedSyncHandler;
import com.cleanroommc.modularui.value.sync.GenericListSyncHandler;
import com.cleanroommc.modularui.value.sync.GenericSyncValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.ItemSlotSH;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.DynamicSyncedWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.SlotGroupWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.slot.ItemSlot;
import com.cleanroommc.modularui.widgets.slot.ModularSlot;
import com.cleanroommc.modularui.widgets.slot.SlotGroup;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.gtnewhorizon.gtnhlib.util.ServerThreadUtil;

import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTRecipe;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;

/** Box-style workflow pages. Selection and persistent edits belong to the server session. */
public final class MTAICAssemblyGui extends MTEMultiBlockBaseGui<MTAICAssemblyModule> {

    private static final int WIDTH = 360;
    private static final int HEIGHT = 250;
    private static final int BACKGROUND = 0xFFA6AEC8;
    private static final int BUTTON = 0xFFBBC4DB;
    private static final int HIGHLIGHT = 0xFFDDE5FF;
    private static final int SHADOW = 0xFF454B61;
    private static final int TEXT = 0xFF30364B;
    private static final int MUTED = 0xFF505974;
    private static final int GREEN = 0xFF246D3C;
    private static final int RED = 0xFFA42E39;
    private int selected;
    private int selectedStep;
    private int editingWorkflow;
    private AssemblyWorkflow.Step editingStep;
    private long editingOperations = 1;
    private int moduleIndex;
    private int recipeIndex;
    private int profile = 1;
    private int materialGroup;
    private boolean packingDebug;
    private AssemblyMachineCatalog.Configuration packingConfiguration;
    private long quantity = 1;
    private long operations = 1;
    private String filter = "";
    private long recipeRevision = -1;
    private String recipeKey = "";
    private List<MTAICAssemblyModule.RecipeChoice> choices = List.of();
    private MTAICAssemblyModule.RecipeChoice importedChoice;
    private boolean neiSelection;
    private PanelSyncManager rootSync;
    private IPanelHandler importerHandler, detailsHandler, resultHandler, selectorHandler;
    private IPanelHandler packagingHandler, diagnosticsHandler, powerHandler;
    private String transferCode = "";

    public MTAICAssemblyGui(MTAICAssemblyModule machine) {
        super(machine);
    }

    private static String tr(String suffix) {
        return StatCollector.translateToLocal("aic.assembly." + suffix)
            .replace("\\n", "\n");
    }

    private static String fmt(String suffix, Object... arguments) {
        return StatCollector.translateToLocalFormatted("aic.assembly." + suffix, arguments)
            .replace("\\n", "\n");
    }

    @Override
    public ModularPanel build(PosGuiData data, PanelSyncManager sync, UISettings settings) {
        rootSync = sync;
        registerSyncValues(sync);
        importerHandler = sync.syncedPanel(AssemblyRecipeImport.PANEL, true, this::importPanel);
        detailsHandler = sync.syncedPanel("assemblyStepDetails", true, this::detailPanel);
        resultHandler = sync.syncedPanel("assemblyFinalRecipe", true, this::finalPanel);
        selectorHandler = sync.syncedPanel("assemblyWorkflows", true, this::workflowPanel);
        packagingHandler = sync.syncedPanel("assemblyPackaging", true, this::packagingPanel);
        diagnosticsHandler = sync.syncedPanel("assemblyDiagnostics", true, this::diagnosticPanel);
        powerHandler = sync.syncedPanel("assemblyPower", true, this::powerPanel);
        sync.registerSyncedAction(AssemblyRecipeImport.ACTION, Side.SERVER, buffer -> {
            try {
                NBTTagCompound recipe = buffer.readNBTTagCompoundFromBuffer();
                if (recipe != null) ServerThreadUtil.addScheduledTask(() -> receiveNEIRecipe(recipe));
            } catch (java.io.IOException invalid) {
                multiblock.status = "aic.assembly.status.invalid";
            }
        });
        // A server-only openPanel() does not send MUI's SYNC_OPEN notification. Acknowledge selection first,
        // then let the client request the native panel-open handshake before any detail data is synchronized.
        sync.registerSyncedAction("openStepDetails", Side.CLIENT, ignored -> detailsHandler.openPanel());
        var editor = sync.syncedPanel("assemblyEditor", true, this::editorPanel);
        var encoder = sync.syncedPanel("assemblyEncoder", true, this::encoderPanel);
        var transfer = sync.syncedPanel("assemblyTransfer", true, this::transferPanel);
        var processing = sync.syncedPanel("assemblyProcessing", true, this::processingDetailsPanel);
        registerInventorySlots(sync, encoder);
        return processingHome(sync, editor, encoder, transfer, processing);
    }

    private void registerInventorySlots(PanelSyncManager sync, IPanelHandler encoder) {
        // Register real slots in the same order on both sides before any subpanel opens.
        // Their sync handlers remain alive on the root panel when a subpanel closes.
        sync.registerSlotGroup(new SlotGroup("packMaterials", 8, 100, true));
        for (int i = 0; i < 20; i++) {
            ModularSlot slot = pageSlot(multiblock.packaging, i, packagingHandler);
            if (i == 0) slot.singletonSlotGroup(10);
            else if (i == 1) slot.singletonSlotGroup(20);
            else if (i == 18) slot.singletonSlotGroup(30);
            else if (i == 19) slot.singletonSlotGroup(-10)
                .accessibility(false, true);
            else slot.slotGroup("packMaterials");
            sync.syncValue("assemblyPack", i, new ItemSlotSH(slot));
        }
        sync.syncValue(
            "assemblyPattern",
            0,
            new ItemSlotSH(pageSlot(multiblock.patternInventory, 0, encoder).singletonSlotGroup(10)));
        sync.syncValue(
            "assemblyPattern",
            1,
            new ItemSlotSH(
                pageSlot(multiblock.patternInventory, 1, encoder).singletonSlotGroup(-10)
                    .accessibility(false, true)));
    }

    private static ModularSlot pageSlot(IItemHandler inventory, int index, IPanelHandler handler) {
        return new ModularSlot(inventory, index) {

            @Override
            public boolean func_111238_b() {
                return super.func_111238_b() && handler.isPanelOpen();
            }

            @Override
            public boolean isItemValid(ItemStack stack) {
                return func_111238_b() && super.isItemValid(stack);
            }

            @Override
            public boolean canTakeStack(EntityPlayer player) {
                return func_111238_b() && super.canTakeStack(player);
            }
        };
    }

    private ItemSlot inventorySlot(String key, int index) {
        return new ItemSlot().syncHandler(rootSync.findSyncHandler(key, index, ItemSlotSH.class));
    }

    private ModularPanel editorPanel(PanelSyncManager sync, IPanelHandler handler) {
        ModularPanel panel = page("assemblyEditor", "title", handler);
        var importer = importerHandler;
        var result = resultHandler;
        var selector = selectorHandler;
        var packaging = packagingHandler;
        var diagnostics = diagnosticsHandler;
        var power = powerHandler;
        indexedAction(sync, "details", index -> {
            var steps = multiblock.workflow(selected).steps;
            if (index < 0 || index >= steps.size()) return;
            selectedStep = index;
            editingWorkflow = selected;
            editingStep = steps.get(index);
            editingOperations = editingStep.operations();
            rootSync.callSyncedAction("openStepDetails");
        });
        indexedAction(sync, "remove", index -> {
            var steps = multiblock.workflow(selected).steps;
            if (index < 0 || index >= steps.size()) return;
            steps.remove(index);
            multiblock.changed(selected);
        });
        indexedAction(sync, "up", index -> move(index, -1));
        indexedAction(sync, "down", index -> move(index, 1));
        serverAction(sync, "scaleUp", () -> scale(2));
        serverAction(sync, "scaleDown", () -> scale(-2));
        StringSyncValue state = textSync(sync, "state", this::machineState);
        panel.child(line(state::getStringValue, 12, 30, 336, 11, MUTED));
        StringSyncValue workflowLabel = textSync(sync, "workflowLabel", () -> fmt("gui.workflow", selected + 1));
        panel.child(text(workflowLabel::getStringValue, 12, 51, 56, 11, TEXT));
        StringSyncValue name = new StringSyncValue(() -> multiblock.workflow(selected).name, value -> {
            multiblock.workflow(selected).name = value.substring(0, Math.min(40, value.length()));
            multiblock.changed(selected);
        }).allowC2S();
        sync.syncValue("name", name);
        panel.child(
            new TextFieldWidget().value(name)
                .setMaxLength(40)
                .pos(72, 46)
                .size(172, 18));
        panel.child(localButton(() -> tr("gui.chooseWorkflow"), selector::openPanel, 252, 46, 96, 18));
        rule(panel, 12, 70, 336);
        var program = dataSync(sync, "program", this::programData);
        panel.child(dynamic(sync, "programRows", program, tag -> {
            ListWidget<IWidget, ?> list = list(224, 122);
            NBTTagList rows = tag.getTagList("steps", 10);
            for (int i = 0; i < rows.tagCount(); i++) {
                final int index = i;
                NBTTagCompound entry = rows.getCompoundTagAt(i);
                ParentWidget<?> row = new ParentWidget<>().size(216, 26);
                row.child(icon(() -> entry.getCompoundTag("machine"), 0, 3, 18));
                row.child(line(() -> fmt("gui.stepCount", index + 1, entry.getString("count")), 24, 2, 100, 10, TEXT));
                row.child(text(() -> itemName(entry.getCompoundTag("machine"), 100), 24, 14, 100, 10, MUTED));
                row.child(indexIcon(sync, "details", index, GuiTextures.EDIT, GREEN, "gui.details", 128, 4, 18));
                row.child(
                    indexIcon(sync, "remove", index, GuiTextures.REMOVE, RED, "gui.remove", 150, 4, 18)
                        .onMousePressed(mouse -> {
                            if (net.minecraft.client.gui.GuiScreen.isShiftKeyDown())
                                sync.callSyncedAction("remove", buffer -> buffer.writeInt(index));
                            return true;
                        }));
                row.child(indexIcon(sync, "up", index, GuiTextures.MOVE_UP, TEXT, "up", 172, 4, 18));
                row.child(indexIcon(sync, "down", index, GuiTextures.MOVE_DOWN, TEXT, "down", 194, 4, 18));
                list.child(row);
            }
            ParentWidget<?> append = new ParentWidget<>().size(216, 26);
            append.child(text(() -> fmt("gui.step", rows.tagCount() + 1), 24, 8, 100, 11, TEXT));
            append.child(localIcon(GuiTextures.ADD, GREEN, "import.title", importer::openPanel, 128, 4, 18));
            list.child(append);
            return list;
        }, 12, 78, 224, 122));
        panel.child(localIcon(GuiTextures.PLAY, GREEN, "gui.calculate", result::openPanel, 260, 80, 40));
        panel.child(button(sync, "scaleUp", () -> "×2", 308, 80, 32, 18));
        panel.child(button(sync, "scaleDown", () -> "÷2", 308, 102, 32, 18));
        panel.child(text(() -> tr("gui.calculate"), 248, 130, 100, 18, TEXT));
        StringSyncValue validation = textSync(sync, "validation", this::validationText);
        var validity = dataSync(sync, "validity", () -> {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setBoolean("valid", workflowValid());
            return tag;
        });
        panel.child(new IDrawable.DrawableWidget((context, x, y, width, height, theme) -> {
            boolean valid = validity.getValue()
                .getBoolean("valid");
            (valid ? GuiTextures.CHECKMARK.withColorOverride(GREEN) : GuiTextures.CLOSE.withColorOverride(RED))
                .draw(context, x, y, width, height, theme);
        }).pos(286, 150)
            .size(22)
            .tooltipDynamic(t -> t.addLine(validation.getStringValue())));
        panel.child(scroll(validation::getStringValue, 246, 180, 102, 20));
        rule(panel, 12, 205, 336);
        panel.child(localButton(() -> tr("gui.packaging"), packaging::openPanel, 12, 213, 96, 18));
        panel.child(localButton(() -> tr("gui.diagnostics"), diagnostics::openPanel, 114, 213, 72, 18));
        panel.child(localButton(() -> tr("gui.powerSettings"), power::openPanel, 192, 213, 72, 18));
        panel.child(localButton(() -> tr("gui.finalRecipe"), result::openPanel, 270, 213, 78, 18));
        StringSyncValue status = textSync(sync, "status", () -> StatCollector.translateToLocal(multiblock.status));
        panel.child(line(status::getStringValue, 12, 237, 336, 10, TEXT));
        return panel;
    }

    private ModularPanel processingHome(PanelSyncManager sync, IPanelHandler editor, IPanelHandler encoder,
        IPanelHandler transfer, IPanelHandler processing) {
        ModularPanel panel = page("aicIntegratedAssembly", "gui.processing", null, 420, 304);
        var layout = dataSync(sync, "flowLayout", multiblock::processingLayout);
        var progress = dataSync(sync, "flowProgress", multiblock::processingMetrics);
        StringSyncValue state = textSync(sync, "state", this::machineState);
        StringSyncValue status = textSync(
            sync,
            "assemblyStatus",
            () -> StatCollector.translateToLocal(multiblock.status));
        panel.child(line(state::getStringValue, 12, 32, 304, 10, MUTED));
        panel.child(line(() -> {
            String queued = progress.getValue()
                .getString("queued");
            return fmt(
                "gui.processingSummary",
                progress.getValue()
                    .getInteger("running"),
                queued.isEmpty() ? "0" : queued);
        }, 12, 48, 396, 10, TEXT));
        panel.child(new IDrawable.DrawableWidget((context, x, y, width, height, theme) -> {
            GuiDraw.drawRect(x, y, width, height, SHADOW);
            GuiDraw.drawRect(x + 1, y + 1, width - 2, height - 2, 0xFF16232E);
        }).pos(12, 62)
            .size(396, 148));
        panel.child(dynamic(sync, "flowRows", layout, tag -> {
            ListWidget<IWidget, ?> list = list(388, 140);
            NBTTagList rows = tag.getTagList("rows", 10);
            for (int i = 0; i < rows.tagCount(); i++) {
                NBTTagCompound row = rows.getCompoundTagAt(i);
                String id = row.getString("id");
                list.child(
                    processingRow(
                        row,
                        () -> progress.getValue()
                            .getCompoundTag("entries")
                            .getCompoundTag(id),
                        376));
            }
            if (rows.tagCount() == 0) list.child(text(() -> tr("gui.noProcessingFlows"), 8, -1, 360, 56, 0xFFB9CBD3));
            return list;
        }, 16, 66, 388, 140));
        panel.child(line(status::getStringValue, 188, 214, 220, 10, TEXT));
        panel.child(localButton(() -> tr("title"), editor::openPanel, 188, 230, 104, 18));
        panel.child(localButton(() -> tr("gui.encoder"), encoder::openPanel, 300, 230, 108, 18));
        panel.child(localButton(() -> tr("gui.transfer"), transfer::openPanel, 188, 253, 104, 18));
        panel.child(localButton(() -> tr("gui.processingDetails"), processing::openPanel, 300, 253, 108, 18));
        panel.child(localButton(() -> tr("gui.packaging"), packagingHandler::openPanel, 188, 276, 66, 18));
        panel.child(localButton(() -> tr("gui.diagnostics"), diagnosticsHandler::openPanel, 260, 276, 72, 18));
        panel.child(localButton(() -> tr("gui.powerSettings"), powerHandler::openPanel, 338, 276, 70, 18));
        serverAction(sync, "runToggle", () -> {
            if (baseMetaTileEntity.isAllowedToWork()) baseMetaTileEntity.disableWorking();
            else baseMetaTileEntity.enableWorking();
        });
        panel.child(button(sync, "runToggle", () -> tr("toggle"), 330, 28, 78, 18));
        panel.child(
            SlotGroupWidget.playerInventory(7, false)
                .left(12));
        return panel;
    }

    private static ParentWidget<?> processingRow(NBTTagCompound entry, Supplier<NBTTagCompound> progress, int width) {
        ParentWidget<?> row = new ParentWidget<>().size(width, 44);
        row.child(new IDrawable.DrawableWidget((context, x, y, w, h, theme) -> {
            GuiDraw.drawRect(x, y, w, h - 2, 0xFF223441);
            GuiDraw.drawRect(x + 26, y + 30, w - 30, 10, 0xFF0E1A24);
            NBTTagCompound metric = progress.get();
            int total = metric.getInteger("total");
            if (total > 0) {
                int filled = (int) ((w - 32L) * metric.getInteger("progress") / total);
                int color = metric.getInteger("state") == 3 ? 0xFFAD914A : 0xFF3E9584;
                if (filled > 0) GuiDraw.drawRect(x + 27, y + 31, Math.min(w - 32, filled), 8, color);
            }
        }).size(width, 44));
        row.child(icon(() -> entry.getCompoundTag("machine"), 3, 4, 18));
        row.child(line(() -> {
            String name = entry.getString("name")
                .isEmpty() ? tr("untitled") : entry.getString("name");
            String source = switch (entry.getInteger("source")) {
                case 0 -> fmt("gui.flowBus", entry.getInteger("index"));
                case 1 -> fmt("gui.flowUplink", entry.getInteger("index"));
                default -> fmt("gui.flowAE", entry.getInteger("index"));
            };
            if (entry.getInteger("source") == 1 && entry.hasKey("workflowSlot"))
                source += " · " + fmt("gui.workflow", entry.getInteger("workflowSlot") + 1);
            return source + " · " + name;
        }, 26, 3, width - 130, 10, 0xFFE5EEF1));
        row.child(
            line(
                () -> tr(
                    "gui.flowState." + progress.get()
                        .getInteger("state")),
                width - 98,
                3,
                94,
                10,
                0xFF8DE0CC));
        row.child(
            line(
                () -> fmt(
                    "gui.flowCounts",
                    String.format(
                        "%,d",
                        progress.get()
                            .getLong("batch")),
                    String.format(
                        "%,d",
                        progress.get()
                            .getLong("queued"))),
                26,
                17,
                width - 54,
                10,
                0xFFB9CBD3));
        NBTTagCompound preview = entry.getCompoundTag("preview");
        row.child(
            new IDrawable.DrawableWidget(new ResourceIcon(() -> preview)).pos(width - 21, 13)
                .size(16)
                .tooltipDynamic(t -> { if (preview.hasKey("amount")) ingredientTooltip(t, preview); }));
        row.child(text(() -> {
            var metric = progress.get();
            int total = metric.getInteger("total");
            if (metric.getInteger("state") == 2) return tr("gui.flowState.2");
            if (total <= 0) return tr("gui.flowState." + metric.getInteger("state"));
            return total < 20 ? fmt("gui.progress", metric.getInteger("progress"), total)
                : fmt(
                    "gui.progressSeconds",
                    String.format(java.util.Locale.ROOT, "%.2f", metric.getInteger("progress") / 20d),
                    String.format(java.util.Locale.ROOT, "%.2f", total / 20d));
        }, 26, 30, width - 30, 10, 0xFFE5EEF1).textAlign(Alignment.Center));
        return row;
    }

    private ModularPanel processingDetailsPanel(PanelSyncManager sync, IPanelHandler handler) {
        ModularPanel panel = page("assemblyProcessing", "gui.processingDetails", handler);
        var runtime = dataSync(sync, "runtime", multiblock::runtimeState);
        var contents = dataSync(sync, "contents", multiblock::runtimeContents);
        panel.child(line(() -> tr("gui.uplinkQueue"), 12, 34, 162, 11, TEXT));
        panel.child(dynamic(sync, "queuedRows", contents, tag -> {
            ListWidget<IWidget, ?> rows = list(162, 106);
            NBTTagList queued = tag.getTagList("queued", 10);
            for (int i = 0; i < queued.tagCount(); i++) {
                NBTTagCompound job = queued.getCompoundTagAt(i);
                rows.child(
                    text(
                        () -> (job.getString("name")
                            .isEmpty() ? tr("untitled") : job.getString("name")) + " × "
                            + String.format("%,d", job.getLong("count")),
                        0,
                        -1,
                        150,
                        20,
                        TEXT));
            }
            if (queued.tagCount() == 0) rows.child(text(() -> tr("status.idle"), 0, -1, 150, 14, MUTED));
            return rows;
        }, 12, 50, 162, 106));
        panel.child(text(() -> tr("gui.busMaterials"), 186, 34, 162, 11, TEXT));
        panel.child(dynamic(sync, "busMaterials", contents, tag -> {
            ListWidget<IWidget, ?> rows = list(162, 106);
            for (String key : new String[] { "running", "pending" }) {
                AssemblyResources resources = AssemblyResources.read(tag.getTagList(key, 10));
                if (resources.isEmpty()) continue;
                rows.child(text(() -> tr("materials." + key), 0, -1, 150, 14, MUTED));
                NBTTagList entries = resourceData(resources);
                for (int i = 0; i < entries.tagCount(); i++)
                    rows.child(resourceRow(entries.getCompoundTagAt(i), 150, true));
            }
            return rows;
        }, 186, 50, 162, 106));
        rule(panel, 12, 162, 336);
        panel.child(
            line(
                () -> fmt(
                    "gui.busPorts",
                    runtime.getValue()
                        .getInteger("inputBuses"),
                    runtime.getValue()
                        .getInteger("inputHatches"),
                    runtime.getValue()
                        .getInteger("outputBuses"),
                    runtime.getValue()
                        .getInteger("outputHatches")),
                12,
                172,
                336,
                11,
                MUTED));
        IntSyncValue slot = new IntSyncValue(
            () -> multiblock.busWorkflow + 1,
            value -> multiblock.setBusWorkflow(value - 1)).allowC2S();
        LongSyncValue parallel = new LongSyncValue(() -> multiblock.busParallel, value -> {
            multiblock.busParallel = Math.clamp(value, 1, Integer.MAX_VALUE);
            multiblock.markDirty();
        }).allowC2S();
        sync.syncValue("busWorkflow", slot);
        sync.syncValue("busParallel", parallel);
        panel.child(line(() -> tr("gui.busWorkflow"), 12, 193, 70, 10, TEXT));
        panel.child(
            new TextFieldWidget().value(slot)
                .numbersInt(1, MTAICAssemblyModule.WORKFLOW_COUNT)
                .pos(86, 188)
                .size(46, 18));
        panel.child(line(() -> tr("gui.busParallel"), 152, 193, 74, 10, TEXT));
        panel.child(
            new TextFieldWidget().value(parallel)
                .numbersLong(1, Integer.MAX_VALUE)
                .pos(230, 188)
                .size(118, 18));
        panel.child(
            line(
                () -> fmt(
                    "gui.batchEnergy",
                    runtime.getValue()
                        .getString("energy")),
                12,
                215,
                208,
                10,
                TEXT));
        serverAction(sync, "useEditingWorkflow", () -> multiblock.setBusWorkflow(selected));
        panel.child(button(sync, "useEditingWorkflow", () -> tr("gui.useEditingWorkflow"), 228, 212, 120, 18));
        panel.child(line(() -> tr("gui.busHelp"), 12, 237, 336, 10, MUTED));
        return panel;
    }

    private ModularPanel encoderPanel(PanelSyncManager sync, IPanelHandler handler) {
        ModularPanel panel = page("assemblyEncoder", "gui.encoder", handler);
        var runtime = dataSync(sync, "runtime", multiblock::runtimeState);
        panel.child(line(() -> tr("gui.busWorkflow"), 12, 37, 74, 10, TEXT));
        IntSyncValue slot = new IntSyncValue(
            () -> multiblock.busWorkflow + 1,
            value -> multiblock.setBusWorkflow(value - 1)).allowC2S();
        sync.syncValue("workflow", slot);
        panel.child(
            new TextFieldWidget().value(slot)
                .numbersInt(1, MTAICAssemblyModule.WORKFLOW_COUNT)
                .pos(88, 32)
                .size(44, 18));
        serverAction(sync, "useEditing", () -> multiblock.setBusWorkflow(selected));
        panel.child(button(sync, "useEditing", () -> tr("gui.useEditingWorkflow"), 140, 32, 100, 18));
        serverAction(sync, "automatic", () -> {
            multiblock.autoEncode = !multiblock.autoEncode;
            multiblock.markDirty();
        });
        panel.child(
            button(
                sync,
                "automatic",
                () -> tr(
                    runtime.getValue()
                        .getBoolean("autoEncode") ? "gui.autoEncodeOn" : "gui.autoEncodeOff"),
                248,
                32,
                100,
                18));
        panel.child(inventorySlot("assemblyPattern", 0).pos(22, 64));
        panel.child(text(() -> "→", 78, 68, 24, 12, TEXT));
        panel.child(inventorySlot("assemblyPattern", 1).pos(132, 64));
        panel.child(line(() -> tr("gui.itemSelectors"), 12, 98, 60, 10, TEXT));
        panel.child(line(() -> tr("gui.fluidSelectors"), 12, 120, 60, 10, TEXT));
        StringSyncValue items = new StringSyncValue(
            () -> multiblock.outputSelector(multiblock.busWorkflow, false),
            value -> multiblock.setOutputSelector(multiblock.busWorkflow, false, value)).allowC2S();
        StringSyncValue fluids = new StringSyncValue(
            () -> multiblock.outputSelector(multiblock.busWorkflow, true),
            value -> multiblock.setOutputSelector(multiblock.busWorkflow, true, value)).allowC2S();
        sync.syncValue("items", items);
        sync.syncValue("fluids", fluids);
        panel.child(
            new TextFieldWidget().value(items)
                .setMaxLength(256)
                .pos(76, 93)
                .size(96, 18)
                .tooltip(t -> t.addLine(tr("gui.selectorHelp"))));
        panel.child(
            new TextFieldWidget().value(fluids)
                .setMaxLength(256)
                .pos(76, 115)
                .size(96, 18)
                .tooltip(t -> t.addLine(tr("gui.selectorHelp"))));
        serverAction(sync, "encode", multiblock::encodePattern);
        panel.child(
            button(sync, "encode", () -> tr("gui.encodeOne"), 12, 137, 160, 16)
                .tooltip(t -> t.addLine(tr("gui.encodingHelp"))));
        var preview = dataSync(sync, "outputs", () -> {
            NBTTagCompound tag = new NBTTagCompound();
            try {
                AssemblyResources outputs = multiblock.workflow(multiblock.busWorkflow)
                    .compile()
                    .outputs();
                tag.setTag("outputs", resourceData(outputs));
                AssemblyPatternEncoding.select(
                    outputs,
                    multiblock.outputSelector(multiblock.busWorkflow, false),
                    multiblock.outputSelector(multiblock.busWorkflow, true));
                tag.setBoolean("valid", true);
            } catch (RuntimeException invalid) {
                tag.setBoolean("valid", false);
            }
            return tag;
        });
        panel.child(
            dynamic(
                sync,
                "indexedOutputs",
                preview,
                tag -> indexedOutputs(tag.getTagList("outputs", 10), 164, 100),
                184,
                56,
                164,
                100));
        StringSyncValue status = textSync(sync, "status", () -> StatCollector.translateToLocal(multiblock.status));
        panel.child(line(status::getStringValue, 12, 155, 336, 10, TEXT));
        panel.bindPlayerInventory(5);
        return panel;
    }

    private ModularPanel transferPanel(PanelSyncManager sync, IPanelHandler handler) {
        ModularPanel panel = page("assemblyTransfer", "gui.transfer", handler);
        StringSyncValue label = textSync(
            sync,
            "workflow",
            () -> fmt("gui.activeWorkflow", selected + 1, multiblock.workflow(selected).name));
        panel.child(line(label::getStringValue, 12, 36, 336, 12, TEXT));
        StringSyncValue code = new StringSyncValue(
            () -> transferCode,
            value -> transferCode = value.substring(0, Math.min(AssemblyWorkflowTransfer.MAX_TEXT, value.length())))
                .allowC2S();
        sync.syncValue("code", code);
        panel.child(
            new TextFieldWidget().value(code)
                .setMaxLength(AssemblyWorkflowTransfer.MAX_TEXT)
                .pos(12, 62)
                .size(336, 24));
        sync.registerSyncedAction("copyCode", Side.CLIENT, buffer -> {
            try {
                String value = buffer.readStringFromBuffer(AssemblyWorkflowTransfer.MAX_TEXT);
                net.minecraft.client.gui.GuiScreen.setClipboardString(value);
            } catch (java.io.IOException invalid) {
                throw new IllegalArgumentException("workflow code", invalid);
            }
        });
        serverAction(sync, "export", () -> {
            try {
                transferCode = AssemblyWorkflowTransfer.exportWorkflow(
                    multiblock.workflow(selected),
                    multiblock.outputSelector(selected, false),
                    multiblock.outputSelector(selected, true));
                sync.callSyncedAction("copyCode", buffer -> {
                    try {
                        buffer.writeStringToBuffer(transferCode);
                    } catch (java.io.IOException invalid) {
                        throw new IllegalArgumentException("workflow code", invalid);
                    }
                });
                multiblock.status = "aic.assembly.status.exported";
            } catch (RuntimeException invalid) {
                multiblock.status = "aic.assembly.status.transferFailed";
            }
        });
        serverAction(sync, "import", () -> multiblock.importWorkflow(selected, transferCode));
        panel.child(button(sync, "export", () -> tr("gui.exportClipboard"), 12, 100, 162, 20));
        panel.child(localButton(() -> tr("gui.pasteClipboard"), () -> {
            String value = net.minecraft.client.gui.GuiScreen.getClipboardString();
            code.setStringValue(
                value.substring(0, Math.min(AssemblyWorkflowTransfer.MAX_TEXT, value.length())),
                true,
                true);
        }, 186, 100, 162, 20));
        panel.child(button(sync, "import", () -> tr("gui.importWorkflow"), 186, 132, 162, 20));
        panel.child(localButton(() -> tr("gui.chooseWorkflow"), selectorHandler::openPanel, 12, 132, 162, 20));
        panel.child(scroll(() -> tr("gui.transferHelp"), 12, 170, 336, 48));
        StringSyncValue status = textSync(sync, "status", () -> StatCollector.translateToLocal(multiblock.status));
        panel.child(line(status::getStringValue, 12, 232, 336, 11, TEXT));
        return panel;
    }

    private ModularPanel workflowPanel(PanelSyncManager sync, IPanelHandler handler) {
        ModularPanel panel = page("assemblyWorkflows", "workflows", handler);
        indexedAction(sync, "choose", index -> {
            if (index < 0 || index >= MTAICAssemblyModule.WORKFLOW_COUNT) return;
            selected = index;
            selectedStep = 0;
            handler.closePanel();
        });
        var value = dataSync(sync, "workflows", () -> {
            NBTTagCompound tag = new NBTTagCompound();
            NBTTagList rows = new NBTTagList();
            for (int i = 0; i < MTAICAssemblyModule.WORKFLOW_COUNT; i++) {
                AssemblyWorkflow workflow = multiblock.workflow(i);
                NBTTagCompound row = new NBTTagCompound();
                row.setString("name", workflow.name.isEmpty() ? tr("untitled") : workflow.name);
                row.setInteger("steps", workflow.steps.size());
                row.setBoolean("published", workflow.published);
                row.setBoolean("selected", i == selected);
                if (!workflow.steps.isEmpty()) row.setTag(
                    "machine",
                    controller(
                        workflow.steps.get(0)
                            .module()));
                rows.appendTag(row);
            }
            tag.setTag("rows", rows);
            return tag;
        });
        panel.child(dynamic(sync, "workflowRows", value, tag -> {
            ListWidget<IWidget, ?> list = list(336, 184);
            NBTTagList rows = tag.getTagList("rows", 10);
            for (int i = 0; i < rows.tagCount(); i++) {
                final int index = i;
                NBTTagCompound entry = rows.getCompoundTagAt(i);
                ParentWidget<?> row = new ParentWidget<>().size(324, 26);
                row.child(icon(() -> entry.getCompoundTag("machine"), 0, 3, 18));
                row.child(
                    line(
                        () -> fmt("gui.workflow", index + 1) + "  " + entry.getString("name"),
                        26,
                        2,
                        220,
                        10,
                        entry.getBoolean("selected") ? GREEN : TEXT));
                row.child(
                    line(
                        () -> fmt(
                            "gui.workflowState",
                            entry.getInteger("steps"),
                            tr(entry.getBoolean("published") ? "gui.published" : "gui.draft")),
                        26,
                        14,
                        220,
                        10,
                        MUTED));
                row.child(
                    localButton(
                        () -> tr("gui.open"),
                        () -> sync.callSyncedAction("choose", b -> b.writeInt(index)),
                        256,
                        4,
                        68,
                        18));
                list.child(row);
            }
            return list;
        }, 12, 40, 336, 184));
        panel.child(line(() -> tr("gui.workflowHelp"), 12, 235, 336, 11, MUTED));
        return panel;
    }

    private void move(int index, int direction) {
        var steps = multiblock.workflow(selected).steps;
        int target = index + direction;
        if (index < 0 || index >= steps.size() || target < 0 || target >= steps.size()) return;
        java.util.Collections.swap(steps, index, target);
        multiblock.changed(selected);
    }

    private void scale(int direction) {
        AssemblyWorkflow workflow = multiblock.workflow(selected);
        if (workflow.steps.isEmpty()) return;
        if (direction < 0 && workflow.steps.stream()
            .anyMatch(step -> step.operations() % -direction != 0)) {
            multiblock.status = "aic.assembly.status.cannotHalve";
            return;
        }
        AssemblyWorkflow draft = new AssemblyWorkflow();
        draft.version = workflow.version;
        draft.omitReusableInputs = workflow.omitReusableInputs;
        draft.netSettlement = workflow.netSettlement;
        try {
            for (var step : workflow.steps) {
                long count = direction > 0 ? Math.multiplyExact(step.operations(), direction)
                    : step.operations() / -direction;
                draft.steps.add(new AssemblyWorkflow.Step(step.module(), step.pool(), step.recipe(), count));
            }
            draft.compile();
            workflow.steps.clear();
            workflow.steps.addAll(draft.steps);
            multiblock.changed(selected);
        } catch (ArithmeticException invalid) {
            multiblock.status = "aic.assembly.status.overflow";
        } catch (RuntimeException invalid) {
            multiblock.status = "aic.assembly.status.invalid";
        }
    }

    private NBTTagCompound programData() {
        NBTTagCompound tag = new NBTTagCompound();
        NBTTagList rows = new NBTTagList();
        AssemblyWorkflow workflow = multiblock.workflow(selected);
        for (AssemblyWorkflow.Step step : workflow.steps) {
            NBTTagCompound row = new NBTTagCompound();
            row.setTag("machine", controller(step.module()));
            try {
                GTRecipe recipe = step.resolve();
                long actual = recipe == null ? step.operations()
                    : AssemblyWorkflow.effectiveOperations(
                        AssemblyRecipeConditions.accountingRecipe(step.pool(), recipe, workflow.omitReusableInputs),
                        step.operations(),
                        workflow.version);
                row.setString("count", compact(actual));
            } catch (RuntimeException invalid) {
                row.setString("count", tr("status.overflow"));
            }
            rows.appendTag(row);
        }
        tag.setTag("steps", rows);
        return tag;
    }

    private void receiveNEIRecipe(NBTTagCompound tag) {
        operations = 1;
        neiSelection = true;
        importedChoice = null;
        String pool = tag.getString("assemblyPool");
        tag.removeTag("assemblyPool");
        GTRecipe recipe = new AssemblyWorkflow.Step(null, pool, tag, 1).resolve();
        if (recipe == null) {
            multiblock.status = "aic.assembly.status.invalid";
            return;
        }
        MTAICAssemblyModule.RecipeChoice fallback = null;
        List<ItemStack> modules = multiblock.installedModules();
        for (int i = 0; i < modules.size(); i++) {
            ItemStack module = modules.get(i);
            var configuration = AssemblyMachineCatalog.resolve(module);
            if (configuration == null || !configuration.pools()
                .contains(pool)) continue;
            var candidate = new MTAICAssemblyModule.RecipeChoice(module, pool, recipe);
            if (fallback == null || AssemblyMachineCatalog.permits(module, pool, recipe)) {
                fallback = candidate;
                moduleIndex = i;
            }
            if (AssemblyMachineCatalog.permits(module, pool, recipe)) break;
        }
        if (fallback == null) {
            multiblock.status = "aic.assembly.import.noModule";
            return;
        }
        importedChoice = fallback;
        multiblock.status = "aic.assembly.import.selected";
    }

    private ModularPanel importPanel(PanelSyncManager sync, IPanelHandler handler) {
        // Synced subpanels are cached; reset the draft when this import session closes.
        sync.addCloseListener(player -> operations = 1);
        ModularPanel panel = page(AssemblyRecipeImport.PANEL, "import.title", handler);
        panel.child(text(() -> tr("gui.moduleShort"), 12, 39, 68, 11, TEXT));
        IntSyncValue module = new IntSyncValue(() -> moduleIndex + 1, value -> {
            moduleIndex = Math.max(0, value - 1);
            operations = 1;
            recipeIndex = 0;
            importedChoice = null;
            neiSelection = false;
        }).allowC2S();
        sync.syncValue("module", module);
        panel.child(
            new TextFieldWidget().value(module)
                .numbersInt(1, 1296)
                .pos(82, 34)
                .size(32, 18));
        StringSyncValue search = new StringSyncValue(() -> filter, value -> {
            filter = value;
            operations = 1;
            recipeIndex = 0;
            importedChoice = null;
            neiSelection = false;
        }).allowC2S();
        sync.syncValue("search", search);
        panel.child(
            new TextFieldWidget().value(search)
                .setMaxLength(80)
                .pos(120, 34)
                .size(142, 18)
                .tooltip(t -> t.addLine(tr("filter"))));
        StringSyncValue sourcePool = textSync(sync, "sourcePool", () -> choice() == null ? "" : choice().pool());
        panel.child(
            localButton(
                () -> tr("gui.browseNEI"),
                () -> AssemblyRecipeImport.openPool(sourcePool.getStringValue()),
                270,
                34,
                78,
                18));
        rule(panel, 12, 58, 336);
        var preview = dataSync(sync, "preview", this::previewData);
        panel.child(
            icon(
                () -> preview.getValue()
                    .getCompoundTag("machine"),
                38,
                76,
                30));
        panel.child(
            text(
                () -> fullItemName(
                    preview.getValue()
                        .getCompoundTag("machine")),
                12,
                114,
                88,
                32,
                TEXT));
        serverAction(sync, "recipeBack", () -> browseRecipe(-1));
        serverAction(sync, "recipeNext", () -> browseRecipe(1));
        panel.child(button(sync, "recipeBack", () -> "‹", 12, 156, 18, 18));
        StringSyncValue recipeCount = textSync(sync, "recipeCount", () -> {
            if (neiSelection) return "NEI";
            return choice() == null || choices.isEmpty() ? "0 / 0"
                : (Math.floorMod(recipeIndex, choices.size()) + 1) + " / " + choices.size();
        });
        panel.child(line(recipeCount::getStringValue, 36, 161, 42, 11, TEXT));
        panel.child(button(sync, "recipeNext", () -> "›", 82, 156, 18, 18));
        panel.child(dynamic(sync, "ingredients", preview, tag -> recipeRows(tag, 236, 110), 112, 68, 236, 110));
        rule(panel, 12, 184, 336);
        panel.child(scroll(() -> recipeSummary(preview.getValue()), 12, 194, 210, 36));
        panel.child(text(() -> tr("gui.executions"), 234, 193, 114, 10, TEXT));
        LongSyncValue count = new LongSyncValue(() -> operations, value -> operations = Math.max(1, value)).allowC2S();
        sync.syncValue("operations", count);
        panel.child(
            new TextFieldWidget().value(count)
                .numbersLong(1, Long.MAX_VALUE)
                .pos(234, 207)
                .size(114, 17));
        serverAction(sync, "append", () -> {
            var recipe = choice();
            var workflow = multiblock.workflow(selected);
            if (recipe == null || workflow.steps.size() >= AssemblyWorkflow.MAX_STEPS
                || !AssemblyMachineCatalog.permits(recipe.module(), recipe.pool(), recipe.recipe())) {
                multiblock.status = "aic.assembly.import.invalid";
                return;
            }
            var step = new AssemblyWorkflow.Step(
                recipe.module()
                    .copy(),
                recipe.pool(),
                AssemblyWorkflow.signature(recipe.recipe()),
                operations);
            try {
                AssemblyWorkflow draft = new AssemblyWorkflow();
                draft.version = workflow.version;
                draft.omitReusableInputs = workflow.omitReusableInputs;
                draft.netSettlement = workflow.netSettlement;
                draft.steps.addAll(workflow.steps);
                draft.steps.add(step);
                draft.compile();
            } catch (RuntimeException invalid) {
                multiblock.status = "aic.assembly.import.invalid";
                return;
            }
            workflow.steps.add(step);
            selectedStep = workflow.steps.size() - 1;
            multiblock.changed(selected);
            multiblock.status = "aic.assembly.import.added";
            handler.closePanel();
        });
        panel.child(button(sync, "append", () -> tr("import.confirm"), 234, 229, 114, 17));
        StringSyncValue status = textSync(
            sync,
            "importStatus",
            () -> multiblock.status.startsWith("aic.assembly.import.")
                ? StatCollector.translateToLocal(multiblock.status)
                : tr("import.instructions"));
        panel.child(line(status::getStringValue, 12, 236, 210, 10, TEXT));
        return panel;
    }

    private void browseRecipe(int direction) {
        operations = 1;
        importedChoice = null;
        neiSelection = false;
        recipeIndex += direction;
    }

    private ModularPanel detailPanel(PanelSyncManager sync, IPanelHandler handler) {
        ModularPanel panel = page("assemblyStepDetails", "gui.details", handler);
        var preview = dataSync(sync, "stepPreview", () -> {
            if (editingStep == null) return new NBTTagCompound();
            AssemblyWorkflow workflow = multiblock.workflow(editingWorkflow);
            NBTTagCompound tag = recipeData(
                editingStep.module(),
                editingStep.pool(),
                editingStep.resolve(),
                editingOperations,
                workflow.version,
                workflow.omitReusableInputs);
            tag.setInteger("step", selectedStep + 1);
            return tag;
        });
        panel.child(dynamic(sync, "stepIngredients", preview, tag -> recipeRows(tag, 336, 122), 12, 40, 336, 122));
        rule(panel, 12, 170, 336);
        panel.child(
            icon(
                () -> preview.getValue()
                    .getCompoundTag("machine"),
                12,
                184,
                22));
        panel.child(
            line(
                () -> fullItemName(
                    preview.getValue()
                        .getCompoundTag("machine")),
                42,
                179,
                184,
                10,
                TEXT));
        panel.child(line(() -> recipePower(preview.getValue()), 42, 194, 184, 10, TEXT));
        panel.child(line(() -> recipeDuration(preview.getValue()), 42, 209, 184, 10, TEXT));
        panel.child(
            text(
                () -> fmt(
                    "gui.step",
                    preview.getValue()
                        .getInteger("step")),
                12,
                232,
                58,
                11,
                MUTED));
        panel.child(text(() -> tr("gui.executions"), 234, 180, 114, 10, TEXT));
        LongSyncValue count = new LongSyncValue(
            () -> editingOperations,
            value -> editingOperations = Math.max(1, value)).allowC2S();
        sync.syncValue("executions", count);
        panel.child(
            new TextFieldWidget().value(count)
                .numbersLong(1, Long.MAX_VALUE)
                .pos(234, 194)
                .size(114, 17));
        serverAction(sync, "save", () -> {
            AssemblyWorkflow workflow = multiblock.workflow(editingWorkflow);
            if (selectedStep < 0 || selectedStep >= workflow.steps.size()
                || workflow.steps.get(selectedStep) != editingStep) {
                multiblock.status = "aic.assembly.import.invalid";
                return;
            }
            var replacement = new AssemblyWorkflow.Step(
                editingStep.module(),
                editingStep.pool(),
                editingStep.recipe(),
                editingOperations);
            try {
                AssemblyWorkflow draft = new AssemblyWorkflow();
                draft.version = workflow.version;
                draft.omitReusableInputs = workflow.omitReusableInputs;
                draft.netSettlement = workflow.netSettlement;
                draft.steps.addAll(workflow.steps);
                draft.steps.set(selectedStep, replacement);
                draft.compile();
                workflow.steps.set(selectedStep, replacement);
                multiblock.changed(editingWorkflow);
                multiblock.status = "aic.assembly.gui.saved";
                handler.closePanel();
            } catch (RuntimeException invalid) {
                multiblock.status = "aic.assembly.import.invalid";
            }
        });
        panel.child(button(sync, "save", () -> tr("gui.saveStep"), 234, 222, 114, 20));
        StringSyncValue status = textSync(sync, "status", () -> StatCollector.translateToLocal(multiblock.status));
        panel.child(line(status::getStringValue, 76, 232, 150, 11, MUTED));
        return panel;
    }

    private ModularPanel finalPanel(PanelSyncManager sync, IPanelHandler handler) {
        ModularPanel panel = page("assemblyFinalRecipe", "gui.finalRecipe", handler, WIDTH, 300);
        var value = dataSync(sync, "balance", this::balanceData);
        panel.child(text(() -> tr("inputs"), 12, 34, 160, 11, TEXT));
        panel.child(text(() -> tr("outputs"), 190, 34, 158, 11, TEXT));
        panel.child(
            dynamic(
                sync,
                "netInputs",
                value,
                tag -> resourceRows(tag.getTagList("input", 10), 160, 108, false),
                12,
                50,
                160,
                108));
        panel.child(
            dynamic(
                sync,
                "netOutputs",
                value,
                tag -> indexedOutputs(tag.getTagList("output", 10), 158, 108),
                190,
                50,
                158,
                108));
        rule(panel, 12, 166, 336);
        panel.child(
            line(
                () -> fmt(
                    "gui.energy",
                    value.getValue()
                        .getString("energy")),
                12,
                177,
                176,
                10,
                TEXT));
        panel.child(
            line(
                () -> fmt(
                    "gui.nativeTime",
                    value.getValue()
                        .getString("duration")),
                12,
                191,
                176,
                10,
                TEXT));
        panel.child(
            line(
                () -> fmt(
                    "gui.cycle",
                    value.getValue()
                        .getInteger("cycle")),
                12,
                205,
                176,
                10,
                TEXT));
        panel.child(
            line(
                () -> fmt(
                    "gui.totals",
                    value.getValue()
                        .getInteger("steps"),
                    value.getValue()
                        .getString("operations")),
                12,
                219,
                176,
                10,
                TEXT));
        panel.child(text(() -> tr("gui.requirements"), 196, 173, 120, 10, TEXT));
        panel.child(dynamic(sync, "requirements", value, tag -> {
            ListWidget<IWidget, ?> list = list(152, 38);
            NBTTagList modules = tag.getTagList("modules", 10);
            for (int i = 0; i < modules.tagCount(); i++) {
                NBTTagCompound module = modules.getCompoundTagAt(i);
                ParentWidget<?> row = new ParentWidget<>().size(140, 20);
                row.child(icon(() -> module.getCompoundTag("machine"), 0, 1, 16));
                row.child(
                    text(
                        () -> itemName(module.getCompoundTag("machine"), 116),
                        22,
                        0,
                        116,
                        10,
                        module.getBoolean("installed") ? GREEN : RED));
                row.child(
                    line(
                        () -> tr(module.getBoolean("installed") ? "gui.moduleInstalled" : "gui.moduleMissing"),
                        22,
                        10,
                        116,
                        10,
                        MUTED));
                list.child(row);
            }
            return list;
        }, 196, 187, 152, 38));
        serverAction(sync, "publish", () -> {
            multiblock.publish(selected);
            if ("aic.assembly.status.published".equals(multiblock.status)) handler.closePanel();
        });
        serverAction(sync, "withdraw", () -> multiblock.changed(selected));
        serverAction(sync, "refund", multiblock::refundQueued);
        outputSelectors(panel, sync, () -> selected, 236, 258);
        panel.child(button(sync, "withdraw", () -> tr("withdraw"), 12, 282, 80, 16));
        panel.child(button(sync, "refund", () -> tr("refund"), 98, 282, 84, 16));
        panel.child(
            button(sync, "publish", () -> tr("publish"), 192, 282, 156, 16).setEnabledIf(
                widget -> value.getValue()
                    .getBoolean("valid"))
                .tooltipDynamic(
                    tooltip -> tooltip.addLine(
                        value.getValue()
                            .getString("validation"))));
        panel.child(new IDrawable.DrawableWidget((context, x, y, width, height, theme) -> {
            boolean valid = value.getValue()
                .getBoolean("valid");
            (valid ? GuiTextures.CHECKMARK.withColorOverride(GREEN) : GuiTextures.CLOSE.withColorOverride(RED))
                .draw(context, x, y, width, height, theme);
        }).pos(328, 170)
            .size(18)
            .tooltipDynamic(
                t -> t.addLine(
                    value.getValue()
                        .getString("validation"))));
        return panel;
    }

    private void outputSelectors(ModularPanel panel, PanelSyncManager sync, IntSupplier workflow, int y, int helpY) {
        StringSyncValue items = new StringSyncValue(
            () -> multiblock.outputSelector(workflow.getAsInt(), false),
            value -> multiblock.setOutputSelector(workflow.getAsInt(), false, value)).allowC2S();
        StringSyncValue fluids = new StringSyncValue(
            () -> multiblock.outputSelector(workflow.getAsInt(), true),
            value -> multiblock.setOutputSelector(workflow.getAsInt(), true, value)).allowC2S();
        sync.syncValue("items", items);
        sync.syncValue("fluids", fluids);
        panel.child(line(() -> tr("gui.itemSelectors"), 12, y + 5, 60, 10, TEXT));
        panel.child(
            new TextFieldWidget().value(items)
                .setMaxLength(256)
                .pos(76, y)
                .size(96, 18)
                .tooltip(t -> t.addLine(tr("gui.selectorHelp"))));
        panel.child(line(() -> tr("gui.fluidSelectors"), 190, y + 5, 60, 10, TEXT));
        panel.child(
            new TextFieldWidget().value(fluids)
                .setMaxLength(256)
                .pos(252, y)
                .size(96, 18)
                .tooltip(t -> t.addLine(tr("gui.selectorHelp"))));
        panel.child(line(() -> tr("gui.publicationHelp"), 12, helpY, 336, 18, MUTED));
    }

    private static IWidget indexedOutputs(NBTTagList entries, int width, int height) {
        ListWidget<IWidget, ?> rows = list(width, height);
        int itemIndex = 0;
        int fluidIndex = 0;
        for (int i = 0; i < entries.tagCount(); i++) {
            NBTTagCompound entry = entries.getCompoundTagAt(i);
            boolean fluid = entry.hasKey("fluidStack");
            int index = fluid ? ++fluidIndex : ++itemIndex;
            ParentWidget<?> row = new ParentWidget<>().size(width - 12, 28);
            row.child(text(() -> tr(fluid ? "gui.fluid" : "gui.item") + " " + index, 0, 2, 34, 10, MUTED));
            row.child(resourceRow(entry, width - 50, true).left(38));
            rows.child(row);
        }
        return rows;
    }

    private NBTTagCompound balanceData() {
        NBTTagCompound tag = new NBTTagCompound();
        AssemblyWorkflow workflow = multiblock.workflow(selected);
        tag.setInteger("steps", workflow.steps.size());
        tag.setString("validation", validationText());
        try {
            var compiled = workflow.compile();
            tag.setTag("input", resourceData(compiled.inputs()));
            tag.setTag("output", resourceData(compiled.outputs()));
            try {
                var run = multiblock.runPlan(compiled);
                tag.setString("energy", String.format("%,d", run.energy));
                String maintenance = run.upkeep.describe();
                if (!run.roundItems.isEmpty()) maintenance += "\n" + fmt("gui.roundItems", run.roundItems.describe());
                tag.setString("validation", tag.getString("validation") + maintenance);
            } catch (RuntimeException unavailable) {
                tag.setString("energy", "—");
            }
            BigInteger ticks = BigInteger.ZERO;
            BigInteger total = BigInteger.ZERO;
            Map<AssemblyMachineCatalog.Configuration, ItemStack> requirements = new LinkedHashMap<>();
            for (var step : compiled.steps()) {
                GTRecipe recipe = step.resolve();
                GTRecipe prepared = AssemblyRecipeConditions
                    .accountingRecipe(step.pool(), recipe, workflow.omitReusableInputs);
                long count = AssemblyWorkflow.effectiveOperations(prepared, step.operations(), workflow.version);
                total = total.add(BigInteger.valueOf(count));
                ticks = ticks.add(
                    BigInteger.valueOf(recipe.mDuration)
                        .multiply(BigInteger.valueOf(count)));
                requirements.putIfAbsent(
                    AssemblyMachineCatalog.resolve(step.module())
                        .identity(),
                    step.module());
            }
            tag.setString("duration", duration(ticks));
            tag.setString("operations", String.format("%,d", total));
            tag.setInteger("cycle", multiblock.cycleTicks(compiled));
            NBTTagList modules = new NBTTagList();
            for (var requirement : requirements.entrySet()) {
                NBTTagCompound module = new NBTTagCompound();
                module.setTag("machine", controller(requirement.getValue()));
                module.setBoolean("installed", multiblock.moduleQuantity(requirement.getValue()) > 0);
                modules.appendTag(module);
            }
            tag.setTag("modules", modules);
            tag.setBoolean("valid", workflowValid());
        } catch (RuntimeException invalid) {
            tag.setString("energy", "—");
            tag.setString("duration", "—");
            tag.setString("operations", "—");
        }
        return tag;
    }

    private boolean workflowValid() {
        try {
            var compiled = multiblock.workflow(selected)
                .compile();
            multiblock.declaredOutputs(selected, compiled);
            return !compiled.inputs()
                .isEmpty()
                && !compiled.outputs()
                    .isEmpty()
                && multiblock.hasModules(compiled)
                && multiblock.hasRecipeEnvironment(compiled)
                && compiled.voltage() <= multiblock.getProcessingVoltage();
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    private String validationText() {
        if (multiblock.workflow(selected).steps.isEmpty()) return tr("gui.empty");
        try {
            var compiled = multiblock.workflow(selected)
                .compile();
            if (compiled.outputs()
                .isEmpty()) return tr("status.noNetOutputs");
            if (compiled.inputs()
                .isEmpty()) return tr("status.noNetInputs");
            try {
                multiblock.declaredOutputs(selected, compiled);
            } catch (IllegalArgumentException invalid) {
                return tr("status.outputSelectors");
            }
            try {
                multiblock.runPlan(compiled);
            } catch (IllegalArgumentException unavailable) {
                return switch (String.valueOf(unavailable.getMessage())) {
                    case "godforge" -> tr("status.godforge");
                    case "heavy" -> tr("status.rotors");
                    case "modules" -> tr("gui.moduleMissing");
                    default -> tr("invalidWorkflow");
                };
            }
            if (!multiblock.hasRecipeEnvironment(compiled)) return tr("status.environment");
            if (compiled.voltage() > multiblock.getProcessingVoltage()) return tr("gui.voltageLow");
            return tr(multiblock.workflow(selected).published ? "gui.published" : "gui.valid");
        } catch (ArithmeticException invalid) {
            return tr("status.overflow");
        } catch (RuntimeException invalid) {
            return tr("invalidWorkflow");
        }
    }

    private NBTTagCompound previewData() {
        var selectedRecipe = choice();
        AssemblyWorkflow workflow = multiblock.workflow(selected);
        return selectedRecipe == null ? new NBTTagCompound()
            : recipeData(
                selectedRecipe.module(),
                selectedRecipe.pool(),
                selectedRecipe.recipe(),
                operations,
                workflow.version,
                workflow.omitReusableInputs);
    }

    private NBTTagCompound recipeData(ItemStack module, String pool, GTRecipe original, long requested, int version,
        boolean omitReusableInputs) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag("machine", controller(module));
        if (original == null) return tag;
        tag.setInteger("power", original.mEUt);
        tag.setInteger("duration", original.mDuration);
        try {
            boolean debug = MTItemProcessingModule.isDebug(module);
            GTRecipe recipe = AssemblyRecipeConditions.accountingRecipe(pool, original, omitReusableInputs);
            long count = AssemblyWorkflow.effectiveOperations(recipe, requested, version);
            tag.setLong("actual", count);
            tag.setLong("batch", AssemblyWorkflow.probabilityBatch(recipe));
            tag.setString(
                "conditions",
                debug ? tr("debugModule.bypasses")
                    : AssemblyRecipeConditions.describe(AssemblyMachineCatalog.resolve(module), pool, original));
            for (boolean output : new boolean[] { false, true }) {
                NBTTagList list = new NBTTagList();
                ItemStack[] items = output ? recipe.mOutputs : recipe.mInputs;
                for (int i = 0; i < items.length; i++) {
                    ItemStack item = items[i];
                    if (item == null) continue;
                    previewResource(
                        list,
                        item,
                        null,
                        item.stackSize,
                        count,
                        output ? recipe.getOutputChance(i) : recipe.getInputChance(i));
                }
                // NC, special-slot items and QFT/chemical catalysts never become assembly deliveries.
                // The native signature still contains them to select the exact original recipe.
                var fluids = output ? recipe.mFluidOutputs : recipe.mFluidInputs;
                for (int i = 0; i < fluids.length; i++) {
                    FluidStack fluid = fluids[i];
                    if (fluid == null) continue;
                    previewResource(
                        list,
                        null,
                        fluid,
                        fluid.amount,
                        count,
                        output ? recipe.getFluidOutputChance(i) : recipe.getFluidInputChance(i));
                }
                tag.setTag(output ? "output" : "input", list);
            }
        } catch (RuntimeException invalid) {
            tag.setString("conditions", tr("import.invalid"));
        }
        return tag;
    }

    private static void previewResource(NBTTagList list, ItemStack icon, FluidStack fluid, int amount, long count,
        int chance) {
        if (amount <= 0 || chance <= 0) return;
        long total = BigInteger.valueOf(amount)
            .multiply(BigInteger.valueOf(count))
            .multiply(BigInteger.valueOf(chance))
            .divide(BigInteger.valueOf(10000))
            .longValueExact();
        if (total > 0) list.appendTag(resource(icon, fluid, total, chance, false));
    }

    private static NBTTagCompound resource(ItemStack icon, FluidStack fluid, long amount, int chance,
        boolean catalyst) {
        NBTTagCompound tag = new NBTTagCompound();
        if (fluid != null) {
            FluidStack display = fluid.copy();
            display.amount = 1;
            tag.setTag("fluidStack", display.writeToNBT(new NBTTagCompound()));
        } else if (icon != null) {
            ItemStack display = icon.copy();
            display.stackSize = 1;
            tag.setTag("icon", display.writeToNBT(new NBTTagCompound()));
        }
        tag.setLong("amount", amount);
        tag.setInteger("chance", chance);
        tag.setBoolean("catalyst", catalyst);
        return tag;
    }

    private static NBTTagList resourceData(AssemblyResources resources) {
        NBTTagList list = new NBTTagList();
        for (var stack : resources.stacks()) {
            list.appendTag(
                stack instanceof IAEItemStack item
                    ? resource(item.getItemStack(), null, stack.getStackSize(), 10000, false)
                    : resource(null, ((IAEFluidStack) stack).getFluidStack(), stack.getStackSize(), 10000, false));
        }
        return list;
    }

    private static IWidget recipeRows(NBTTagCompound tag, int width, int height) {
        ListWidget<IWidget, ?> list = list(width, height);
        for (boolean output : new boolean[] { false, true }) {
            NBTTagList entries = tag.getTagList(output ? "output" : "input", 10);
            if (entries.tagCount() == 0) continue;
            list.child(text(() -> tr(output ? "gui.recipeOutputs" : "gui.recipeInputs"), 0, -1, width - 12, 14, MUTED));
            for (int i = 0; i < entries.tagCount(); i++)
                list.child(resourceRow(entries.getCompoundTagAt(i), width - 12, output));
        }
        if (tag.getTagList("input", 10)
            .tagCount() == 0
            && tag.getTagList("output", 10)
                .tagCount() == 0)
            list.child(
                new TextWidget<>(IKey.lang("aic.assembly.import.instructions")).width(width - 12)
                    .color(TEXT)
                    .shadow(false));
        return list;
    }

    private static IWidget resourceRows(NBTTagList entries, int width, int height, boolean output) {
        ListWidget<IWidget, ?> list = list(width, height);
        for (int i = 0; i < entries.tagCount(); i++)
            list.child(resourceRow(entries.getCompoundTagAt(i), width - 12, output));
        return list;
    }

    private static ParentWidget<?> resourceRow(NBTTagCompound entry, int width, boolean output) {
        ParentWidget<?> row = new ParentWidget<>().size(width, 22);
        row.child(
            new IDrawable.DrawableWidget(new ResourceIcon(() -> entry)).pos(1, 2)
                .size(16)
                .tooltipDynamic(tooltip -> ingredientTooltip(tooltip, entry)));
        row.child(text(() -> trim(resourceName(entry), width - 30), 24, 0, width - 30, 10, TEXT));
        row.child(
            line(
                () -> tr(entry.hasKey("fluidStack") ? "gui.fluid" : "gui.item") + " · "
                    + compact(entry.getLong("amount"))
                    + (entry.hasKey("fluidStack") ? " L" : ""),
                24,
                11,
                width - 30,
                10,
                output ? GREEN : MUTED));
        return row;
    }

    private static void ingredientTooltip(RichTooltip tooltip, NBTTagCompound entry) {
        tooltip.addLine(resourceName(entry));
        tooltip.addLine(
            fmt("import.amount", String.format("%,d", entry.getLong("amount")))
                + (entry.hasKey("fluidStack") ? " L" : ""));
        tooltip.addLine(fmt("import.chance", entry.getInteger("chance") / 100.0));
        if (entry.getBoolean("catalyst")) tooltip.addLine(tr("import.catalyst"));
    }

    private static String resourceName(NBTTagCompound entry) {
        if (entry.hasKey("fluidStack")) {
            FluidStack fluid = FluidStack.loadFluidStackFromNBT(entry.getCompoundTag("fluidStack"));
            return fluid == null ? "?" : fluid.getLocalizedName();
        }
        ItemStack item = ItemStack.loadItemStackFromNBT(entry.getCompoundTag("icon"));
        return item == null ? "?" : item.getDisplayName();
    }

    private static String recipeSummary(NBTTagCompound preview) {
        if (!preview.hasKey("power")) return tr("noRecipes");
        return recipePower(preview) + "   "
            + recipeDuration(preview)
            + "\n"
            + fmt("import.executions", String.format("%,d", preview.getLong("actual")))
            + "\n"
            + fmt("probability.batch", preview.getLong("batch"))
            + "\n"
            + preview.getString("conditions");
    }

    private static String recipePower(NBTTagCompound tag) {
        return fmt("gui.power", String.format("%,d", tag.getInteger("power")));
    }

    private static String recipeDuration(NBTTagCompound tag) {
        return fmt("gui.duration", duration(BigInteger.valueOf(tag.getInteger("duration"))));
    }

    private static String duration(BigInteger ticks) {
        return new BigDecimal(ticks).divide(BigDecimal.valueOf(20))
            .stripTrailingZeros()
            .toPlainString() + " s (" + String.format("%,d", ticks) + " tick)";
    }

    private MTAICAssemblyModule.RecipeChoice choice() {
        if (neiSelection) return importedChoice;
        String key = moduleIndex + "/" + filter;
        if (recipeRevision != multiblock.revision() || !recipeKey.equals(key)) {
            choices = multiblock.recipes(moduleIndex, filter);
            recipeKey = key;
            recipeRevision = multiblock.revision();
        }
        return choices.isEmpty() ? null : choices.get(Math.floorMod(recipeIndex, choices.size()));
    }

    private ModularPanel packagingPanel(PanelSyncManager sync, IPanelHandler handler) {
        ModularPanel panel = page("assemblyPackaging", "pack.title", handler);
        panel.child(text(() -> tr("pack.carrier"), 12, 34, 48, 10, TEXT));
        panel.child(inventorySlot("assemblyPack", 0).pos(20, 48));
        panel.child(text(() -> tr("pack.controller"), 66, 34, 54, 10, TEXT));
        panel.child(inventorySlot("assemblyPack", 1).pos(76, 48));
        panel.child(text(() -> tr("pack.disk"), 126, 34, 54, 10, TEXT));
        panel.child(inventorySlot("assemblyPack", 18).pos(134, 48));
        panel.child(text(() -> tr("pack.output"), 186, 34, 36, 10, GREEN));
        panel.child(inventorySlot("assemblyPack", 19).pos(196, 48));
        panel.child(line(() -> tr("pack.materials"), 12, 71, 208, 10, TEXT));
        for (int i = 2; i < 18; i++)
            panel.child(inventorySlot("assemblyPack", i).pos(12 + (i - 2) % 8 * 18, 84 + (i - 2) / 8 * 18));
        IntSyncValue profileSync = new IntSyncValue(() -> profile, value -> profile = Math.clamp(value, 1, 256))
            .allowC2S();
        LongSyncValue quantitySync = new LongSyncValue(() -> quantity, value -> quantity = Math.max(1, value))
            .allowC2S();
        sync.syncValue("profile", profileSync);
        sync.syncValue("quantity", quantitySync);
        panel.child(line(() -> tr("pack.profile"), 12, 128, 48, 10, TEXT));
        panel.child(
            new TextFieldWidget().value(profileSync)
                .numbersInt(1, 256)
                .pos(62, 123)
                .size(36, 17));
        panel.child(line(() -> tr("pack.quantity"), 108, 128, 48, 10, TEXT));
        panel.child(
            new TextFieldWidget().value(quantitySync)
                .numbersLong(1, Long.MAX_VALUE)
                .pos(158, 123)
                .size(62, 17));
        serverAction(sync, "pack", () -> {
            if (!currentPackingSelection()) {
                multiblock.status = "aic.assembly.status.packfailed";
                return;
            }
            multiblock.packageModule(profile, quantity, false, packingConfiguration.choices());
        });
        serverAction(sync, "unload", () -> multiblock.packageModule(profile, quantity, true));
        panel.child(button(sync, "pack", () -> tr("pack.pack"), 12, 145, 96, 16));
        panel.child(button(sync, "unload", () -> tr("pack.unpack"), 114, 145, 106, 16));
        var bill = dataSync(sync, "bill", this::packagingData);
        serverAction(sync, "materialGroup", () -> cycleMaterial(0));
        serverAction(sync, "materialPrev", () -> cycleMaterial(-1));
        serverAction(sync, "materialNext", () -> cycleMaterial(1));
        panel.child(
            button(
                sync,
                "materialGroup",
                () -> bill.getValue()
                    .getString("group"),
                160,
                84,
                60,
                16).tooltip(t -> t.addLine(tr("pack.groupHelp")))
                    .setEnabledIf(
                        w -> bill.getValue()
                            .hasKey("group")));
        panel.child(
            button(sync, "materialPrev", () -> "<", 160, 102, 18, 17).setEnabledIf(
                w -> bill.getValue()
                    .hasKey("group")));
        panel.child(
            button(sync, "materialNext", () -> ">", 202, 102, 18, 17).setEnabledIf(
                w -> bill.getValue()
                    .hasKey("group")));
        panel.child(
            new IDrawable.DrawableWidget(new ResourceIcon(bill::getValue)).pos(182, 102)
                .size(16)
                .tooltipDynamic(t -> {
                    t.addLine(resourceName(bill.getValue()));
                    t.addLine(
                        bill.getValue()
                            .getString("option"));
                    t.addLine(tr("pack.groupHelp"));
                })
                .setEnabledIf(
                    w -> bill.getValue()
                        .hasKey("group")));
        panel.child(
            text(
                () -> bill.getValue()
                    .getString("header"),
                232,
                34,
                116,
                116,
                TEXT).setEnabledIf(
                    widget -> bill.getValue()
                        .getTagList("materials", 10)
                        .tagCount() == 0));
        panel.child(
            text(
                () -> bill.getValue()
                    .getString("header"),
                232,
                34,
                116,
                36,
                TEXT).setEnabledIf(
                    widget -> bill.getValue()
                        .getTagList("materials", 10)
                        .tagCount() > 0));
        panel.child(
            dynamic(
                sync,
                "materialRows",
                bill,
                tag -> resourceRows(tag.getTagList("materials", 10), 116, 76, false),
                232,
                74,
                116,
                76).setEnabledIf(
                    widget -> bill.getValue()
                        .getTagList("materials", 10)
                        .tagCount() > 0));
        StringSyncValue status = textSync(sync, "packStatus", () -> StatCollector.translateToLocal(multiblock.status));
        panel.child(line(status::getStringValue, 232, 154, 116, 10, TEXT));
        panel.bindPlayerInventory();
        return panel;
    }

    private boolean currentPackingSelection() {
        ItemStack controller = multiblock.packaging.getStackInSlot(1);
        ItemStack carrier = multiblock.packaging.getStackInSlot(0);
        boolean debug = carrier != null && carrier.getItem() instanceof MTItemProcessingModule module
            && module.isDebugVariant();
        return packingConfiguration != null && controller != null
            && packingConfiguration.controller()
                .isItemEqual(controller)
            && packingConfiguration.profile() == profile
            && debug == packingDebug;
    }

    private void cycleMaterial(int direction) {
        if (!currentPackingSelection() || packingConfiguration.selection()
            .isEmpty()) return;
        if (direction == 0) materialGroup = (materialGroup + 1) % packingConfiguration.selection()
            .size();
        else packingConfiguration = packingConfiguration.cycle(materialGroup, direction);
    }

    private NBTTagCompound packagingData() {
        NBTTagCompound tag = new NBTTagCompound();
        try {
            ItemStack carrier = multiblock.packaging.getStackInSlot(0);
            boolean debug = carrier != null && carrier.getItem() instanceof MTItemProcessingModule module
                && module.isDebugVariant();
            if (MTItemProcessingModule.isPacked(carrier)) {
                packingConfiguration = null;
                tag.setTag("materials", resourceData(MTAICAssemblyModule.refundMaterials(carrier)));
                tag.setString("header", fmt("pack.refund", MTItemProcessingModule.quantity(carrier)));
                return tag;
            }
            if (!currentPackingSelection()) {
                materialGroup = 0;
                packingDebug = debug;
                packingConfiguration = debug
                    ? AssemblyMachineCatalog.debugConfiguration(multiblock.packaging.getStackInSlot(1), profile)
                    : AssemblyMachineCatalog.configuration(multiblock.packaging.getStackInSlot(1), profile);
            }
            var configuration = packingConfiguration;
            if (!configuration.selection()
                .isEmpty()) {
                tag.setString(
                    "group",
                    fmt(
                        "pack.group",
                        materialGroup + 1,
                        configuration.selection()
                            .size()));
                tag.setString(
                    "option",
                    fmt(
                        "pack.option",
                        configuration.selection()
                            .get(materialGroup) + 1,
                        configuration.groupSizes()
                            .get(materialGroup)));
                tag.setTag(
                    "icon",
                    configuration.selectedItems()
                        .get(materialGroup)
                        .writeToNBT(new NBTTagCompound()));
            }
            AssemblyResources resources = new AssemblyResources();
            if (!debug) configuration = multiblock.selectedParts(configuration, quantity, true);
            resources.addAll(configuration.materials(), quantity);
            tag.setTag("materials", resourceData(resources));
            tag.setString(
                "header",
                debug ? tr("debugModule.structureBypass")
                    : fmt("conditions.capacity", configuration.heat(), configuration.glassTier()));
        } catch (RuntimeException invalid) {
            packingConfiguration = null;
            tag.setString("header", tr(invalid instanceof ArithmeticException ? "pack.overflow" : "pack.unsupported"));
        }
        return tag;
    }

    private ModularPanel diagnosticPanel(PanelSyncManager sync, IPanelHandler handler) {
        ModularPanel panel = page("assemblyDiagnostics", "diagnostics", handler);
        StringSyncValue state = textSync(sync, "state", multiblock::diagnosticState);
        GenericListSyncHandler<StructureError> errors = multiblock.getStructureErrorsSyncer();
        sync.syncValue("assemblyStructureErrors", errors);
        panel.child(text(state::getStringValue, 12, 40, 336, 42, TEXT));
        rule(panel, 12, 90, 336);
        panel.child(scroll(() -> {
            StringBuilder result = new StringBuilder();
            if (errors.getValue() != null)
                for (StructureError error : errors.getValue()) result.append(error.getDisplayString())
                    .append("\n");
            return result.length() == 0 ? tr("structure.noErrors") : result.toString();
        }, 12, 100, 336, 104));
        serverAction(sync, "check", multiblock::requestAssemblyStructureCheck);
        panel.child(button(sync, "check", () -> tr("structure.check"), 232, 222, 116, 20));
        return panel;
    }

    private ModularPanel powerPanel(PanelSyncManager sync, IPanelHandler handler) {
        ModularPanel panel = page("assemblyPower", "power", handler);
        LongSyncValue voltage = new LongSyncValue(multiblock::getProcessingVoltage, multiblock::setProcessingVoltage)
            .allowC2S();
        sync.syncValue("voltage", voltage);
        panel.child(text(() -> tr("voltage"), 12, 48, 336, 14, TEXT));
        panel.child(
            new TextFieldWidget().value(voltage)
                .numbersLong(1, Long.MAX_VALUE)
                .pos(12, 68)
                .size(336, 20));
        StringSyncValue state = textSync(sync, "state", this::machineState);
        panel.child(text(state::getStringValue, 12, 112, 336, 14, TEXT));
        serverAction(sync, "enable", () -> {
            if (baseMetaTileEntity.isAllowedToWork()) baseMetaTileEntity.disableWorking();
            else baseMetaTileEntity.enableWorking();
        });
        panel.child(button(sync, "enable", () -> tr("toggle"), 12, 136, 160, 20));
        rule(panel, 12, 174, 336);
        panel.child(text(() -> tr("probability"), 12, 188, 336, 38, MUTED));
        return panel;
    }

    private String machineState() {
        return tr(multiblock.isConnected() ? "linked" : "disconnected") + " · "
            + tr(multiblock.mMachine ? "formed" : "unformed")
            + " · "
            + tr(baseMetaTileEntity.isAllowedToWork() ? "enabled" : "disabled");
    }

    private static ModularPanel page(String name, String title, IPanelHandler handler) {
        return page(name, title, handler, WIDTH, HEIGHT);
    }

    private static ModularPanel page(String name, String title, IPanelHandler handler, int width, int height) {
        ModularPanel panel = new ModularPanel(name).size(width, height)
            .background(new Bevel(BACKGROUND));
        if (handler != null)
            panel.child(localIcon(GuiTextures.MOVE_LEFT, TEXT, "gui.back", handler::closePanel, 10, 8, 18));
        panel.child(
            line(() -> tr(title), handler == null ? 12 : 36, 12, handler == null ? width - 54 : width - 78, 12, TEXT));
        panel.child(
            localIcon(
                GuiTextures.CLOSE,
                TEXT,
                "gui.close",
                handler == null ? panel::closeIfOpen : handler::closePanel,
                width - 30,
                8,
                18));
        return panel;
    }

    private static GenericSyncValue<NBTTagCompound, ?> dataSync(PanelSyncManager sync, String key,
        Supplier<NBTTagCompound> getter) {
        GenericSyncValue<NBTTagCompound, ?> value = new GenericSyncValue<>(
            () -> sync.isClient() ? new NBTTagCompound() : getter.get(),
            ByteBufAdapters.NBT);
        sync.syncValue(key, value);
        return value;
    }

    private static DynamicSyncedWidget<?> dynamic(PanelSyncManager sync, String key,
        GenericSyncValue<NBTTagCompound, ?> value, Function<NBTTagCompound, IWidget> builder, int x, int y, int width,
        int height) {
        // MUI values have one listener; a final recipe drives three separate lists.
        Runnable previous = value.getChangeListener();
        var linked = new DynamicLinkedSyncHandler<>(value).widgetProvider((manager, v) -> builder.apply(v.getValue()));
        if (previous != null) {
            Runnable current = value.getChangeListener();
            value.setChangeListener(() -> {
                previous.run();
                current.run();
            });
        }
        sync.syncValue(key, linked);
        return new DynamicSyncedWidget<>().syncHandler(linked)
            .pos(x, y)
            .size(width, height);
    }

    private static ListWidget<IWidget, ?> list(int width, int height) {
        return new ListWidget<>().size(width, height);
    }

    private static NBTTagCompound controller(ItemStack module) {
        if (module == null || !module.hasTagCompound()) return new NBTTagCompound();
        return (NBTTagCompound) module.getTagCompound()
            .getCompoundTag("assembly")
            .getCompoundTag("controller")
            .copy();
    }

    private static String fullItemName(NBTTagCompound tag) {
        ItemStack item = ItemStack.loadItemStackFromNBT(tag);
        return item == null ? "" : item.getDisplayName();
    }

    private static String itemName(NBTTagCompound tag, int width) {
        ItemStack item = ItemStack.loadItemStackFromNBT(tag);
        return item == null ? "" : trim(item.getDisplayName(), width);
    }

    private static String trim(String value, int width) {
        var font = Minecraft.getMinecraft().fontRenderer;
        return font.getStringWidth(value) <= width ? value
            : font.trimStringToWidth(value, Math.max(0, width - 8)) + "…";
    }

    private static IWidget icon(Supplier<NBTTagCompound> stack, int x, int y, int size) {
        return new IDrawable.DrawableWidget(new ResourceIcon(() -> {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setTag("icon", stack.get());
            return tag;
        })).pos(x, y)
            .size(size)
            .tooltipDynamic(t -> {
                ItemStack item = ItemStack.loadItemStackFromNBT(stack.get());
                if (item != null) t.addLine(item.getDisplayName());
            });
    }

    private static void indexedAction(PanelSyncManager sync, String action, IntConsumer task) {
        sync.registerSyncedAction(action, Side.SERVER, buffer -> {
            int index = buffer.readInt();
            ServerThreadUtil.addScheduledTask(() -> task.accept(index));
        });
    }

    private static void serverAction(PanelSyncManager sync, String action, Runnable task) {
        sync.registerSyncedAction(action, Side.SERVER, ignored -> ServerThreadUtil.addScheduledTask(task));
    }

    private static StringSyncValue textSync(PanelSyncManager sync, String key, Supplier<String> getter) {
        StringSyncValue value = new StringSyncValue(() -> "", null, () -> {
            String text = getter.get()
                .replace("\r", "")
                .replace("\\n", "\n");
            return text.substring(0, Math.min(30000, text.length()));
        }, null);
        sync.syncValue(key, value);
        return value;
    }

    private static TextWidget<?> text(Supplier<String> value, int x, int y, int width, int height, int color) {
        TextWidget<?> widget = new TextWidget<>(
            IKey.dynamic(
                () -> value.get()
                    .replace("\r", "")
                    .replace("\\n", "\n"))).width(width)
                        .height(height)
                        .color(color)
                        .shadow(false)
                        .textAlign(Alignment.TopLeft);
        // -1 leaves the vertical position to ListWidget's native flow layout.
        return y < 0 ? widget.left(x) : widget.pos(x, y);
    }

    private static TextWidget<?> line(Supplier<String> value, int x, int y, int width, int height, int color) {
        return text(() -> trim(value.get(), width), x, y, width, height, color)
            .tooltipDynamic(tooltip -> tooltip.addLine(value.get()));
    }

    private static IWidget scroll(Supplier<String> value, int x, int y, int width, int height) {
        return list(width, height).pos(x, y)
            .child(
                new TextWidget<>(
                    IKey.dynamic(
                        () -> value.get()
                            .replace("\r", "")
                            .replace("\\n", "\n"))).width(width - 12)
                                .color(TEXT)
                                .shadow(false)
                                .textAlign(Alignment.TopLeft));
    }

    private static ButtonWidget<?> button(PanelSyncManager sync, String action, Supplier<String> label, int x, int y,
        int width, int height) {
        return localButton(label, () -> sync.callSyncedAction(action), x, y, width, height);
    }

    private static ButtonWidget<?> localButton(Supplier<String> label, Runnable action, int x, int y, int width,
        int height) {
        return new ButtonWidget<>().pos(x, y)
            .size(width, height)
            .background(new Bevel(BUTTON))
            .overlay(
                IKey.dynamic(label)
                    .color(TEXT))
            .onMousePressed(mouse -> {
                action.run();
                return true;
            });
    }

    private static ButtonWidget<?> localIcon(UITexture texture, int color, String tooltip, Runnable action, int x,
        int y, int size) {
        return new ButtonWidget<>().pos(x, y)
            .size(size)
            .background(new Bevel(BUTTON))
            .overlay(
                texture.withColorOverride(color)
                    .asIcon()
                    .size(Math.max(12, size - 8)))
            .tooltip(t -> t.addLine(tr(tooltip)))
            .onMousePressed(mouse -> {
                action.run();
                return true;
            });
    }

    private static ButtonWidget<?> indexIcon(PanelSyncManager sync, String action, int index, UITexture texture,
        int color, String tooltip, int x, int y, int size) {
        return localIcon(
            texture,
            color,
            tooltip,
            () -> sync.callSyncedAction(action, b -> b.writeInt(index)),
            x,
            y,
            size);
    }

    private static void rule(ModularPanel panel, int x, int y, int width) {
        panel.child(new IDrawable.DrawableWidget((context, dx, dy, w, h, theme) -> {
            GuiDraw.drawRect(dx, dy, w, 1, SHADOW);
            GuiDraw.drawRect(dx, dy + 1, w, 1, HIGHLIGHT);
        }).pos(x, y)
            .size(width, 2));
    }

    private static String compact(long amount) {
        String[] suffix = { "", "K", "M", "G", "T", "P", "E" };
        double value = amount;
        int unit = 0;
        while (value >= 1000 && unit < suffix.length - 1) {
            value /= 1000;
            unit++;
        }
        return unit == 0 ? Long.toString(amount)
            : String.format(java.util.Locale.ROOT, value >= 100 ? "%.0f%s" : "%.1f%s", value, suffix[unit]);
    }

    private record Bevel(int fill) implements IDrawable {

        @SideOnly(Side.CLIENT)
        @Override
        public void draw(GuiContext context, int x, int y, int width, int height, WidgetTheme theme) {
            GuiDraw.drawRect(x, y, width, height, fill);
            GuiDraw.drawRect(x, y, width, 2, HIGHLIGHT);
            GuiDraw.drawRect(x, y, 2, height, HIGHLIGHT);
            GuiDraw.drawRect(x + width - 2, y + 2, 2, height - 2, SHADOW);
            GuiDraw.drawRect(x + 2, y + height - 2, width - 2, 2, SHADOW);
        }
    }

    /** Native item renderer; fluids use their own texture rather than a synthetic GT display item. */
    private record ResourceIcon(Supplier<NBTTagCompound> entry) implements IDrawable {

        @SideOnly(Side.CLIENT)
        @Override
        public void draw(GuiContext context, int x, int y, int width, int height, WidgetTheme theme) {
            NBTTagCompound tag = entry.get();
            GlStateManager.color(1, 1, 1, 1);
            try {
                if (tag.hasKey("fluidStack")) {
                    FluidStack fluid = FluidStack.loadFluidStackFromNBT(tag.getCompoundTag("fluidStack"));
                    GuiDraw.drawFluidTexture(fluid, x, y, width, height, context.getCurrentDrawingZ());
                } else {
                    ItemStack item = ItemStack.loadItemStackFromNBT(tag.getCompoundTag("icon"));
                    if (item != null) {
                        item.stackSize = 1;
                        GuiDraw.drawItem(item, x, y, width, height, context.getCurrentDrawingZ());
                    }
                }
            } finally {
                GlStateManager.color(1, 1, 1, 1);
            }
        }
    }
}
