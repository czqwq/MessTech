package com.MessTech.common.machine;

import static org.junit.Assert.assertEquals;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.MessTech.common.machine.NanoScaleAuxiliary.Balance;

public class NanoScaleAuxiliaryTest {

    @Test
    public void paysAtProgressZeroAndBeforeEveryTwentiethTick() {
        assertEquals(1, NanoScaleAuxiliary.paymentsLeft(1, 0));
        assertEquals(1, NanoScaleAuxiliary.paymentsLeft(20, 0));
        assertEquals(0, NanoScaleAuxiliary.paymentsLeft(20, 1));
        assertEquals(3, NanoScaleAuxiliary.paymentsLeft(50, 0));
        assertEquals(2, NanoScaleAuxiliary.paymentsLeft(50, 20));
        assertEquals(1, NanoScaleAuxiliary.paymentsLeft(50, 40));
        assertEquals(0, NanoScaleAuxiliary.paymentsLeft(50, 41));
        assertEquals(107374183L, NanoScaleAuxiliary.paymentsLeft(Integer.MAX_VALUE, 0));
    }

    @Test
    public void aPartialReserveSurvivesReloadAndFailedPayment() {
        Balance coolant = new Balance(1000, 1);
        assertEquals(1500, coolant.deposit(1500, 50));
        assertEquals(0, coolant.due());
        coolant.paid();
        NBTTagCompound entry = new NBTTagCompound();
        coolant.save(entry, 0);
        Balance restored = new Balance(1000, 1);
        restored.load(entry, 0, 50, 20);
        assertEquals(500, restored.due());
        // A failed external debit never calls paid().
        assertEquals(500, restored.due());
        restored.paid();
        assertEquals(1000, restored.due());
    }

    @Test
    public void discountedWatersHaveSeparateBalancesAndLeaveExcessInTheBuffer() {
        float discount = 0.8F * 0.6F;
        Balance first = new Balance(1000, discount);
        Balance second = new Balance(800, discount);
        assertEquals(480, first.due());
        assertEquals(384, second.due());
        assertEquals(960, first.deposit(2000, 21));
        assertEquals(0, first.deposit(1000, 21));
        assertEquals(284, second.deposit(284, 21));
        assertEquals(0, first.due());
        assertEquals(100, second.due());
        first.paid();
        second.paid();
        assertEquals(0, first.due());
        assertEquals(384, second.due());
    }

    @Test
    public void clampsSavedLongAmountsAndDefaultsOldSavesToZero() {
        NBTTagCompound entry = new NBTTagCompound();
        Balance water = new Balance(1000, 1);
        water.load(entry, 1, 50, 0);
        assertEquals(1000, water.due());
        water.deposit(Integer.MAX_VALUE, Integer.MAX_VALUE);
        water.deposit(Integer.MAX_VALUE, Integer.MAX_VALUE);
        water.save(entry, 1);
        assertEquals(2L * Integer.MAX_VALUE, entry.getLong("auxRemaining1"));
        water.load(entry, 1, 50, 20);
        water.save(entry, 1);
        assertEquals(2000, entry.getLong("auxRemaining1"));
        entry.setLong("auxRemaining1", -1000);
        water.load(entry, 1, 50, 20);
        assertEquals(1000, water.due());
    }
}
