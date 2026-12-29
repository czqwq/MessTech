package com.MessTech.common.items;

import java.util.Arrays;
import java.util.function.Supplier;

import net.minecraft.item.ItemStack;

import com.MessTech.common.mixin.late.CircuitComponentInvoker;

import gregtech.api.enums.ItemList;
import gregtech.common.tileentities.machines.multi.nanochip.util.CircuitCalibration;
import gregtech.common.tileentities.machines.multi.nanochip.util.CircuitComponent;

/** Names are vacuum conveyor NBT keys. IDs are saved item damage values. Never renumber or rename either. */
public enum MTTranscendentComponent {

    MTPhaseWafer(24000, null),
    MTUnsyncedCore(24001, null),
    MTTranscendentCore(24002, null),
    MTTranscendentBoard(24003, null),
    MTTranscendentFrame(24004, null),
    MTTranscendentProcessor(24005, () -> ItemList.Circuit_TranscendentProcessor.get(1)),
    MTTranscendentAssembly(24006, () -> ItemList.Circuit_TranscendentAssembly.get(1)),
    MTTranscendentComputer(24007, () -> ItemList.Circuit_TranscendentComputer.get(1)),
    MTTranscendentMainframe(24008, () -> ItemList.Circuit_TranscendentMainframe.get(1));

    private final int id;
    private final Supplier<ItemStack> real;

    MTTranscendentComponent(int id, Supplier<ItemStack> real) {
        this.id = id;
        this.real = real;
    }

    /** Called only during CircuitComponent class initialization. Do not resolve ItemList stacks here. */
    public static CircuitComponent[] appendTo(CircuitComponent[] original) {
        MTTranscendentComponent[] additions = values();
        CircuitComponent[] result = Arrays.copyOf(original, original.length + additions.length);
        int next = original.length;
        for (MTTranscendentComponent entry : additions) {
            for (int i = 0; i < next; i++) {
                if (result[i].metaId == entry.id || result[i].name()
                    .equals(entry.name())) {
                    throw new IllegalStateException("NAC component collision: " + entry + " / " + result[i]);
                }
            }
            result[next] = CircuitComponentInvoker.messtech$create(
                entry.name(),
                next,
                entry.id,
                "messtech.nac." + entry.name(),
                entry.real,
                null,
                entry.real == null,
                CircuitCalibration.NONE);
            next++;
        }
        return result;
    }

    public static boolean isNacOnly(CircuitComponent component) {
        return component != null && component.metaId >= MTPhaseWafer.id
            && component.metaId <= MTTranscendentMainframe.id;
    }

    public CircuitComponent component() {
        CircuitComponent component = CircuitComponent.tryGetFromMetaId(id);
        if (component == null || !name().equals(component.name())) {
            throw new IllegalStateException("Missing NAC component " + name());
        }
        return component;
    }

    public ItemStack packet(int count) {
        return component().getFakeStack(count);
    }
}
