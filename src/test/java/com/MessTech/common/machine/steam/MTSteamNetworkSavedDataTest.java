package com.MessTech.common.machine.steam;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigInteger;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class MTSteamNetworkSavedDataTest {

    private final UUID owner = UUID.randomUUID();
    private final UUID guest = UUID.randomUUID();
    private final MTSteamNetworkSavedData data = new MTSteamNetworkSavedData("test");

    @Test
    public void sharesOnlyWhileJoinedAndPersistsExactAmountsAcrossReload() {
        BigInteger large = BigInteger.ONE.shiftLeft(90)
            .add(BigInteger.valueOf(12345));
        assertTrue(data.setBalance(owner, large));
        assertTrue(data.adjust(guest, BigInteger.TEN));
        assertTrue(data.join(guest, owner));
        assertEquals(1_000_000L, data.draw(guest, 1_000_000L));
        assertTrue(data.isDirty());
        NBTTagCompound tag = new NBTTagCompound();
        data.writeToNBT(tag);
        MTSteamNetworkSavedData restored = new MTSteamNetworkSavedData("restored");
        restored.readFromNBT(tag);
        assertEquals(owner, restored.networkOf(guest));
        assertEquals(large.subtract(BigInteger.valueOf(1_000_000)), restored.balance(guest));
        assertFalse(restored.join(owner, UUID.randomUUID()));
        assertTrue(restored.join(guest, guest));
        assertEquals(BigInteger.TEN, restored.balance(guest));
        assertEquals(large.subtract(BigInteger.valueOf(1_000_000)), restored.balance(owner));
    }

    @Test
    public void refusesNegativeBalancesAndDebitsOnlyAvailableSteam() {
        assertTrue(data.adjust(owner, BigInteger.valueOf(35)));
        assertFalse(data.adjust(owner, BigInteger.valueOf(-36)));
        assertFalse(data.setBalance(owner, BigInteger.valueOf(-1)));
        assertEquals(0L, data.draw(owner, -1));
        assertEquals(35L, data.draw(owner, 1_000_000L));
        assertEquals(0L, data.draw(owner, 1_000_000L));
        assertEquals(BigInteger.ZERO, data.balance(owner));
    }

    @Test
    public void joiningThroughAnotherGuestDoesNotCreateAChain() {
        UUID second = UUID.randomUUID();
        assertTrue(data.join(guest, owner));
        assertTrue(data.join(second, guest));
        assertTrue(data.join(guest, guest));
        assertEquals(owner, data.networkOf(second));
        assertTrue(data.adjust(second, BigInteger.valueOf(2_147_483_647_000L)));
        assertEquals(2_147_483_647_000L, data.draw(owner, Long.MAX_VALUE));
        assertEquals(BigInteger.ZERO, data.balance(second));
    }
}
