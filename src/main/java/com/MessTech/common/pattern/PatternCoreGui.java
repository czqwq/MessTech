package com.MessTech.common.pattern;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

import com.MessTech.common.machine.hatch.MTPatternIntegrationCore;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.RichTooltip;
import com.cleanroommc.modularui.utils.item.IItemHandler;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.InteractionSyncHandler;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.PagedWidget;
import com.cleanroommc.modularui.widgets.ToggleButton;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.slot.ModularSlot;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;

import appeng.api.config.TerminalFontSize;
import appeng.api.implementations.ICraftingPatternItem;
import appeng.client.render.StackSizeRenderer;
import appeng.items.misc.ItemEncodedPattern;
import gregtech.api.modularui2.GTGuiTextures;
import gregtech.common.gui.modularui.hatch.base.MTEHatchBaseGui;
import gregtech.common.gui.modularui.util.PatternSlot;

/** Fifteen columns, eight rows, eight pages. Player inventory stays below the page controls. */
public final class PatternCoreGui extends MTEHatchBaseGui<MTPatternIntegrationCore> {

    public PatternCoreGui(MTPatternIntegrationCore core) {
        super(core);
    }

    @Override
    protected int getBasePanelWidth() {
        return 290;
    }

    @Override
    protected int getBasePanelHeight() {
        return 316;
    }

    @Override
    protected Flow createBottomLeftCornerFlow(ModularPanel panel, PanelSyncManager sync) {
        return super.createBottomLeftCornerFlow(panel, sync).child(
            new ToggleButton()
                .value(
                    new BooleanSyncValue(machine::allowsPatternOptimization, machine::setAllowsPatternOptimization)
                        .allowC2S())
                .overlay(GTGuiTextures.OVERLAY_BUTTON_PATTERN_OPTIMIZE)
                .addTooltipLine(IKey.lang("machine.pattern.mapping.optimize"))
                .addTooltip(true, IKey.lang("GT5U.infodata.hatch.crafting_input_me.optimize_pattern.enable"))
                .addTooltip(false, IKey.lang("GT5U.infodata.hatch.crafting_input_me.optimize_pattern.disabled")));
    }

    @Override
    protected ParentWidget<?> createContentSection(ModularPanel panel, PanelSyncManager sync) {
        PageState state = new PageState();
        PagedWidget.Controller controller = new PagedWidget.Controller();
        PagedWidget<?> pages = new PagedWidget<>().controller(controller)
            .size(270, 144)
            .pos(0, 0);
        for (int page = 0; page < MTPatternIntegrationCore.PAGES; page++) {
            ParentWidget<?> grid = new ParentWidget<>().size(270, 144);
            String group = "mt_patterns_" + page;
            sync.registerSlotGroup(group, 15);
            for (int cell = 0; cell < MTPatternIntegrationCore.PAGE_SIZE; cell++) {
                int slot = page * MTPatternIntegrationCore.PAGE_SIZE + cell;
                final int currentPage = page;
                IntSyncValue factor = new IntSyncValue(
                    () -> machine.multiplier(slot),
                    value -> { if (state.editing && state.page == currentPage) machine.setMultiplier(slot, value); })
                        .allowC2S();
                sync.syncValue("mt_multiplier_" + slot, factor);
                grid.child(
                    new CorePatternSlot(machine, factor)
                        .slot(new CorePageSlot(machine.inventoryHandler, slot, state).slotGroup(group))
                        .setEnabledIf(widget -> !state.editing)
                        .pos(cell % 15 * 18, cell / 15 * 18));
                grid.child(
                    new TextFieldWidget().value(factor)
                        .formatAsInteger(true)
                        .numbersInt(1, Integer.MAX_VALUE)
                        .setMaxLength(10)
                        .background(GTGuiTextures.BACKGROUND_TEXT_FIELD)
                        .size(18, 18)
                        .pos(cell % 15 * 18, cell / 15 * 18)
                        .setEnabledIf(widget -> state.editing)
                        .tooltip(t -> t.addLine(IKey.lang("machine.pattern.mapping.slot", slot + 1))));
            }
            pages.addPage(grid);
        }
        ParentWidget<?> content = super.createContentSection(panel, sync);
        content.child(pages);
        // Server widgets are never initialized. Only slot access state is shared with the server.
        for (int page = 0; page < MTPatternIntegrationCore.PAGES; page++) {
            final int index = page;
            content.child(
                new ButtonWidget<>().size(28, 18)
                    .pos(23 + page * 28, 148)
                    .overlay(IKey.str(Integer.toString(page + 1)))
                    .syncHandler(new InteractionSyncHandler().setOnMousePressed(mouse -> {
                        if (mouse.mouseButton != 0) return;
                        state.select(index);
                        if (mouse.isClient() && controller.isInitialised()) controller.setPage(index);
                    })));
        }
        content.child(
            new ToggleButton().value(new BooleanSyncValue(() -> state.editing, state::setEditing).allowC2S())
                .overlay(GTGuiTextures.OVERLAY_BUTTON_X2)
                .size(18)
                .pos(0, 170)
                .addTooltipLine(IKey.lang("machine.pattern.mapping.edit")));
        content.child(
            IKey.lang("machine.pattern.mapping.label")
                .asWidget()
                .pos(21, 174)
                .size(80, 12));
        IntSyncValue batchFactor = new IntSyncValue(() -> state.factor, value -> state.factor = Math.max(1, value))
            .allowC2S();
        content.child(
            new TextFieldWidget().value(batchFactor)
                .formatAsInteger(true)
                .numbersInt(1, Integer.MAX_VALUE)
                .setMaxLength(10)
                .size(44, 18)
                .pos(226, 170)
                .background(GTGuiTextures.BACKGROUND_TEXT_FIELD)
                .tooltip(t -> t.addLine(IKey.lang("machine.pattern.mapping.factor"))));
        content.child(batchButton("×2", "machine.pattern.mapping.double", () -> machine.mapAll(2, true)).pos(104, 170));
        content.child(batchButton("=1", "machine.pattern.mapping.reset", () -> machine.mapAll(1, false)).pos(134, 170));
        content.child(
            batchButton("×N", "machine.pattern.mapping.multiply", () -> machine.mapAll(batchFactor.getIntValue(), true))
                .pos(164, 170));
        content.child(
            batchButton("=N", "machine.pattern.mapping.set", () -> machine.mapAll(batchFactor.getIntValue(), false))
                .pos(194, 170));
        return content;
    }

    private ButtonWidget<?> batchButton(String label, String tooltip, Runnable action) {
        return new ButtonWidget<>().size(28, 18)
            .overlay(IKey.str(label))
            .tooltip(t -> t.addLine(IKey.lang(tooltip)))
            .syncHandler(
                new InteractionSyncHandler()
                    .setOnMousePressed(mouse -> { if (mouse.mouseButton == 0 && !mouse.isClient()) action.run(); }));
    }

    /** Per-open-container state; slot access must not depend on the client widget lifecycle. */
    private static final class PageState {

        private final List<CorePageSlot> slots = new ArrayList<>();
        private int page;
        private boolean editing;
        private int factor = 2;

        private void select(int page) {
            this.page = page;
            for (var slot : slots) slot.setEnabled(slot.isSelected());
        }

        private void setEditing(boolean editing) {
            this.editing = editing;
            for (var slot : slots) slot.setEnabled(slot.isSelected());
        }
    }

    private static final class CorePageSlot extends ModularSlot {

        private final PageState state;
        private final int page;

        private CorePageSlot(IItemHandler handler, int index, PageState state) {
            super(handler, index);
            this.state = state;
            this.page = index / MTPatternIntegrationCore.PAGE_SIZE;
            state.slots.add(this);
            setEnabled(isSelected());
        }

        private boolean isSelected() {
            return !state.editing && state.page == page;
        }

        @Override
        public boolean func_111238_b() {
            return isSelected() && super.func_111238_b();
        }

        @Override
        public boolean isItemValid(ItemStack stack) {
            return isSelected() && super.isItemValid(stack);
        }

        @Override
        public boolean canTakeStack(EntityPlayer player) {
            return isSelected() && super.canTakeStack(player);
        }

        @Override
        public boolean canDragIntoSlot() {
            return isSelected() && super.canDragIntoSlot();
        }
    }

    private static final class CorePatternSlot extends PatternSlot {

        private final MTPatternIntegrationCore core;
        private final IntSyncValue factor;

        private CorePatternSlot(MTPatternIntegrationCore core, IntSyncValue factor) {
            this.core = core;
            this.factor = factor;
        }

        @Override
        public void buildTooltip(ItemStack stack, RichTooltip tooltip) {
            ItemStack mapped = MachinePatternMapping.mapped(
                stack,
                factor.getIntValue(),
                core.getBaseMetaTileEntity()
                    .getWorld());
            super.buildTooltip(mapped, tooltip);
            if (stack != null && stack.getItem() instanceof ICraftingPatternItem) {
                tooltip.addLine(IKey.lang("machine.pattern.mapping.current", factor.getIntValue()));
                tooltip.addLine(
                    IKey.lang(
                        MachinePatternMetadata.valid(stack) ? "machine.pattern.valid" : "machine.pattern.invalid"));
            }
        }

        @Override
        protected void drawSlotAmountText(int amount, String format) {
            ItemStack stack = getSlot().getStack();
            if (stack == null || !(stack.getItem() instanceof ItemEncodedPattern item)) {
                super.drawSlotAmountText(amount, format);
                return;
            }
            var output = item.getOutputAE(stack);
            if (output == null) return;
            int multiplier = Math.max(1, factor.getIntValue());
            long total = output.getStackSize() > Long.MAX_VALUE / multiplier ? Long.MAX_VALUE
                : output.getStackSize() * multiplier;
            if (total > 1)
                StackSizeRenderer.drawStackSize(1, 1, total, getContext().getFontRenderer(), TerminalFontSize.SMALL);
        }
    }
}
