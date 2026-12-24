package com.MessTech.common.machine.steam;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

import gregtech.api.interfaces.IOutputBusTransaction;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.metatileentity.implementations.MTEHatchVoidBus;
import gregtech.api.util.GTUtility;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchSteamBusOutput;

public class MTSteamItemOutputTest {

    private final MTEHatchOutputBus standard = new MTEHatchOutputBus("standard", 1, new String[0], null) {

        @Override
        public boolean isValid() {
            return true;
        }
    };
    private final MTEHatchSteamBusOutput steam = new MTEHatchSteamBusOutput("steam", 1, new String[0], null) {

        @Override
        public boolean isValid() {
            return true;
        }
    };

    @Test
    public void ordinaryBusAloneKeepsOutputAfterAllSnapshotsCommit() {
        // Open every snapshot first, just as ItemEjectionHelper does. A duplicate empty snapshot would erase the item.
        List<IOutputBusTransaction> transactions = new ArrayList<>();
        for (var bus : MTSteamItemOutput.collect(List.of(), List.of(standard, standard))) {
            transactions.add(bus.createTransaction());
        }
        Item product = new Item();
        ItemStack stack = new ItemStack(product, 32, 0);
        assertTrue(
            transactions.get(0)
                .storePartial(GTUtility.ItemId.create(product, 0, null), stack, 32, 32));
        assertEquals(0, stack.stackSize);
        assertNull(standard.mInventory[0]);
        transactions.forEach(IOutputBusTransaction::commit);
        assertSame(product, standard.mInventory[0].getItem());
        assertEquals(32, standard.mInventory[0].stackSize);
    }

    @Test
    public void steamAndVoltageBusesShareOneOrderedList() {
        assertEquals(List.of(steam), MTSteamItemOutput.collect(List.of(steam), List.of()));
        assertEquals(List.of(standard), MTSteamItemOutput.collect(List.of(), List.of(standard)));
        assertEquals(List.of(steam, standard), MTSteamItemOutput.collect(List.of(steam), List.of(steam, standard)));
    }

    @Test
    public void skipsDetachedAndUnlockedVoidBuses() {
        MTEHatchOutputBus detached = new MTEHatchOutputBus("detached", 1, new String[0], null);
        MTEHatchVoidBus voidBus = new MTEHatchVoidBus("void", 1, new String[0], null) {

            @Override
            public boolean isValid() {
                return true;
            }
        };
        assertTrue(
            MTSteamItemOutput.collect(List.of(voidBus), List.of(detached))
                .isEmpty());
        voidBus.mInventory[0] = new ItemStack(new Item());
        assertEquals(List.of(voidBus), MTSteamItemOutput.collect(List.of(voidBus), List.of(detached)));
    }
}
