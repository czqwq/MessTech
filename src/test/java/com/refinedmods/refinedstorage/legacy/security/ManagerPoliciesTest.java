package com.refinedmods.refinedstorage.legacy.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.UUID;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.network.security.SecurityPolicy;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

public class ManagerPoliciesTest {

    private static final UUID OWNER = new UUID(1, 2);
    private static final UUID PLAYER = new UUID(3, 4);
    private static final UUID OTHER = new UUID(5, 6);

    @Test
    public void anEmptyManagerLocksTheNetworkButNotItsOwner() {
        ManagerPolicies policies = new ManagerPolicies();
        assertTrue(policies.allows(PLAYER, Permission.OPEN));
        assertTrue(policies.allows(null, Permission.OPEN));
        policies.add(OWNER, Collections.emptyMap(), null);
        for (Permission permission : Permission.values()) {
            assertTrue(policies.allows(OWNER, permission));
            assertFalse(policies.allows(PLAYER, permission));
            assertFalse(policies.allows(null, permission));
        }
    }

    @Test
    public void aMatchingCardTakesPrecedenceOverFallbackAcrossTheOwnersManagers() {
        ManagerPolicies policies = new ManagerPolicies();
        policies.add(OWNER, Collections.emptyMap(), SecurityPolicy.of(Permission.BUILD));
        policies.add(OWNER, Collections.singletonMap(PLAYER, SecurityPolicy.of(Permission.OPEN)), null);
        assertTrue(policies.allows(PLAYER, Permission.OPEN));
        assertFalse(policies.allows(PLAYER, Permission.BUILD));
        assertFalse(policies.allows(OTHER, Permission.OPEN));
        assertTrue(policies.allows(OTHER, Permission.BUILD));
        assertFalse(policies.allows(null, Permission.BUILD));
    }

    @Test
    public void explicitDenyWinsWhenTwoManagersDisagree() {
        ManagerPolicies policies = new ManagerPolicies();
        policies.add(OWNER, Collections.singletonMap(PLAYER, SecurityPolicy.of(Permission.EXTRACT)), null);
        policies
            .add(OWNER, Collections.singletonMap(PLAYER, SecurityPolicy.of()), SecurityPolicy.of(Permission.EXTRACT));
        assertFalse(policies.allows(PLAYER, Permission.EXTRACT));
        assertTrue(policies.allows(OTHER, Permission.EXTRACT));
    }

    @Test
    public void attachingAnotherOwnersManagerCannotOverrideAnExistingManager() {
        ManagerPolicies policies = new ManagerPolicies();
        policies.add(OWNER, Collections.emptyMap(), null);
        policies.add(OTHER, Collections.singletonMap(PLAYER, SecurityPolicy.of(Permission.EXTRACT)), null);
        assertFalse(policies.allows(PLAYER, Permission.EXTRACT));
        assertFalse(policies.allows(OTHER, Permission.EXTRACT));
        assertFalse(policies.allows(OWNER, Permission.EXTRACT));
    }

    @Test
    public void selectedPermissionsRoundTripIndependentlyAndClearPreservesOtherTags() {
        ItemStack card = new ItemStack(new Item());
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("Custom", "preserved");
        card.setTagCompound(tag);
        for (Permission permission : Permission.values()) {
            assertTrue(SecurityCards.allowed(card, permission));
            assertFalse(SecurityCards.modified(card, permission));
        }
        SecurityCards.set(card, Permission.SECURITY, false);
        SecurityCards.set(card, Permission.OPEN, true);
        ItemStack copy = card.copy();
        assertFalse(
            SecurityCards.policy(copy)
                .isAllowed(Permission.SECURITY));
        assertTrue(
            SecurityCards.policy(copy)
                .isAllowed(Permission.OPEN));
        assertTrue(SecurityCards.modified(copy, Permission.OPEN));
        SecurityCards.set(copy, Permission.OPEN, null);
        assertTrue(SecurityCards.allowed(copy, Permission.OPEN));
        assertFalse(SecurityCards.modified(copy, Permission.OPEN));
        assertFalse(SecurityCards.allowed(copy, Permission.SECURITY));
        assertTrue(SecurityCards.modified(card, Permission.OPEN));
        SecurityCards.clear(copy);
        assertTrue(SecurityCards.allowed(copy, Permission.SECURITY));
        assertEquals(
            "preserved",
            copy.getTagCompound()
                .getString("Custom"));
    }
}
