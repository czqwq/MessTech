package com.MessTech.common.machine.tardis;

import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import com.MessTech.common.gui.base.MTMultiMachineBaseGui;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widgets.ListWidget;

final class TardisGui extends MTMultiMachineBaseGui<MTTardisBox> {

    TardisGui(MTTardisBox machine) {
        super(machine);
    }

    @Override
    protected boolean shouldDisplayRecipeLock() {
        return false;
    }

    @Override
    protected ListWidget<IWidget, ?> createTerminalTextWidget(PanelSyncManager sync, ModularPanel parent) {
        ListWidget<IWidget, ?> list = super.createTerminalTextWidget(sync, parent);
        IntSyncValue arrays = new IntSyncValue(() -> multiblock.arrays);
        IntSyncValue scan = new IntSyncValue(multiblock::checked);
        IntSyncValue built = new IntSyncValue(multiblock::built);
        LongSyncValue plasma = new LongSyncValue(() -> multiblock.plasma);
        LongSyncValue required = new LongSyncValue(
            () -> multiblock.batch == null && multiblock.quote != null ? multiblock.quote.plasma() : 0);
        IntSyncValue circuit = new IntSyncValue(() -> multiblock.quote == null ? 0 : multiblock.quote.overclock());
        StringSyncValue cost = new StringSyncValue(
            () -> multiblock.quote == null ? "" : multiblock.quote.displayEnergy());
        StringSyncValue pending = new StringSyncValue(
            () -> multiblock.batch != null && multiblock.batch.complete() ? multiblock.batch.describe() : "");
        sync.syncValue("tardisArrays", arrays);
        sync.syncValue("tardisScan", scan);
        sync.syncValue("tardisBuild", built);
        sync.syncValue("tardisTank", plasma);
        sync.syncValue("tardisRequired", required);
        sync.syncValue("tardisOC", circuit);
        sync.syncValue("tardisEU", cost);
        sync.syncValue("tardisPending", pending);
        list.child(
            IKey.dynamic(
                () -> translateToLocalFormatted(
                    "machine.tardis.gui.build",
                    built.getIntValue(),
                    multiblock.plan.blocks))
                .asWidget()
                .fullWidth()
                .setEnabledIf(w -> built.getIntValue() > 0));
        list.child(
            IKey.dynamic(
                () -> translateToLocalFormatted(
                    "machine.tardis.gui.scan",
                    scan.getIntValue(),
                    multiblock.plan.chunkCount))
                .asWidget()
                .fullWidth()
                .setEnabledIf(w -> scan.getIntValue() < multiblock.plan.chunkCount));
        list.child(
            IKey.dynamic(() -> translateToLocalFormatted("machine.tardis.gui.arrays", arrays.getIntValue()))
                .asWidget()
                .fullWidth()
                .marginTop(2));
        list.child(
            IKey.dynamic(
                () -> translateToLocalFormatted(
                    "machine.tardis.gui.parallel",
                    TardisCycle.parallelFor(arrays.getIntValue())))
                .asWidget()
                .fullWidth());
        list.child(
            IKey.dynamic(
                () -> translateToLocalFormatted(
                    "machine.tardis.gui.plasma",
                    plasma.getLongValue(),
                    required.getLongValue()))
                .asWidget()
                .fullWidth()
                .setEnabledIf(w -> required.getLongValue() > plasma.getLongValue()));
        list.child(
            IKey.dynamic(
                () -> translateToLocalFormatted(
                    "machine.tardis.gui.energy",
                    circuit.getIntValue(),
                    cost.getStringValue()))
                .asWidget()
                .fullWidth()
                .setEnabledIf(
                    w -> !cost.getStringValue()
                        .isEmpty()));
        list.child(
            IKey.dynamic(pending::getStringValue)
                .asWidget()
                .fullWidth()
                .setEnabledIf(
                    w -> !pending.getStringValue()
                        .isEmpty()));
        return list;
    }
}
