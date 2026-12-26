package com.MessTech.common.machine.mega;

import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import com.MessTech.common.gui.base.MTMultiMachineBaseGui;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widgets.ListWidget;

import bartworks.API.enums.CircuitImprint;

/** Keep translated circuit names client-side. Only sync membership while the terminal is open. */
final class MegaCircuitGui extends MTMultiMachineBaseGui<MTLargeCircuitAssemblyChamber> {

    MegaCircuitGui(MTLargeCircuitAssemblyChamber machine) {
        super(machine);
    }

    @Override
    protected boolean shouldDisplayRecipeLock() {
        return false;
    }

    @Override
    protected ListWidget<IWidget, ?> createTerminalTextWidget(PanelSyncManager sync, ModularPanel parent) {
        ListWidget<IWidget, ?> list = super.createTerminalTextWidget(sync, parent);
        IntSyncValue total = new IntSyncValue(multiblock.imprints::size);
        sync.syncValue("imprintCount", total);
        list.child(
            IKey.dynamic(() -> translateToLocalFormatted("machine.megacircuit.count", total.getIntValue()))
                .asWidget()
                .fullWidth()
                .marginTop(2));
        for (CircuitImprint imprint : CircuitImprint.VALUES) {
            if (!imprint.sourceMod.isModLoaded()) continue;
            BooleanSyncValue known = new BooleanSyncValue(() -> multiblock.imprints.contains(imprint.id));
            sync.syncValue("imprint" + imprint.id, known);
            list.child(
                IKey.str(
                    imprint.circuit.get(1)
                        .getDisplayName())
                    .asWidget()
                    .fullWidth()
                    .setEnabledIf(widget -> multiblock.getMachineMode() == 1 && known.getBoolValue()));
        }
        return list;
    }
}
