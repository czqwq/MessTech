package com.MessTech.common.machine.steam;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;

import net.minecraft.item.ItemStack;

import org.jetbrains.annotations.Nullable;

import com.google.common.collect.Iterables;

import gregtech.api.interfaces.IOutputBus;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.metatileentity.implementations.MTEHatchVoidBus;
import gregtech.api.util.ItemEjectionHelper;

final class MTSteamItemOutput {

    private MTSteamItemOutput() {}

    // Each GT transaction snapshots the entire inventory. A second commit for the same bus could undo the first.
    static List<IOutputBus> collect(List<MTEHatchOutputBus> steam, List<MTEHatchOutputBus> standard) {
        List<IOutputBus> outputs = new ArrayList<>(steam.size() + standard.size());
        IdentityHashMap<MTEHatchOutputBus, Boolean> seen = new IdentityHashMap<>();
        for (MTEHatchOutputBus bus : Iterables.concat(steam, standard)) {
            if (bus == null || !bus.isValid() || seen.put(bus, Boolean.TRUE) != null) continue;
            if (bus instanceof MTEHatchVoidBus voidBus && !voidBus.isLocked()) continue;
            outputs.add(bus);
        }
        return outputs;
    }

    /** Stage the actual rolled batch, including all parallel outputs. Discard partial transactions on failure. */
    @Nullable
    static ItemEjectionHelper prepare(List<IOutputBus> buses, ItemStack[] items) {
        ItemEjectionHelper output = new ItemEjectionHelper(buses, true);
        return output.ejectItems(Arrays.asList(items), 1) == 1 ? output : null;
    }
}
