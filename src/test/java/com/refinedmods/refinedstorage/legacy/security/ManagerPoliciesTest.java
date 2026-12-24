package com.refinedmods.refinedstorage.legacy.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.UUID;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.network.security.SecurityPolicy;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

public class ManagerPoliciesTest {

    private static final UUID OWNER = new UUID(1, 2);
    private static final UUID PLAYER = new UUID(3, 4);
    private static final UUID OTHER = new UUID(5, 6);

    @Test
    public void anEmptyManagerLocksTheNetworkEvenForItsOwner() {
        ManagerPolicies policies = new ManagerPolicies();
        assertTrue(policies.allows(PLAYER, Permission.OPEN));
        assertTrue(policies.allows(null, Permission.OPEN));
        policies.add(OWNER, Collections.emptyMap(), null);
        for (Permission permission : Permission.values()) {
            assertFalse(policies.allows(OWNER, permission));
            assertFalse(policies.allows(PLAYER, permission));
            assertFalse(policies.allows(null, permission));
        }
    }

    @Test
    public void managerRecoveryIsLocalAndNeverGrantsResourceAccess() {
        for (Permission permission : Permission.values()) {
            assertFalse(RSAccess.canManageOwnDevice(OWNER, null, permission));
            assertFalse(RSAccess.canManageOwnDevice(OWNER, OTHER, permission));
            assertEquals(
                permission == Permission.OPEN || permission == Permission.SECURITY
                    || permission == Permission.CONFIGURE
                    || permission == Permission.BUILD,
                RSAccess.canManageOwnDevice(OWNER, OWNER, permission));
        }
        ManagerPolicies policies = new ManagerPolicies();
        policies.add(OWNER, Collections.singletonMap(OWNER, SecurityPolicy.of(Permission.INSERT)), null);
        assertTrue(policies.allows(OWNER, Permission.INSERT));
        assertFalse(policies.allows(OWNER, Permission.EXTRACT));
    }

    @Test
    public void fallbackDenyWinsButDoesNotOverrideExplicitOwnerCard() {
        ManagerPolicies policies = new ManagerPolicies();
        policies.add(OWNER, Collections.emptyMap(), SecurityPolicy.of(Permission.OPEN));
        policies.add(OWNER, Collections.singletonMap(OWNER, SecurityPolicy.of(Permission.OPEN)), SecurityPolicy.of());
        assertTrue(policies.allows(OWNER, Permission.OPEN));
        assertFalse(policies.allows(PLAYER, Permission.OPEN));
        assertFalse(policies.allows(null, Permission.OPEN));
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
        SecurityCards.bind(card, PLAYER, "Alex");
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
        assertFalse(SecurityCards.modified(copy, Permission.SECURITY));
        assertEquals(PLAYER, SecurityCards.player(copy));
        assertEquals("Alex", SecurityCards.name(copy));
        SecurityCards.unbind(copy);
        assertNull(SecurityCards.player(copy));
        assertEquals(
            "preserved",
            copy.getTagCompound()
                .getString("Custom"));
    }

    @Test
    public void savedManagerCardsRetainTheirPriorityWhenAnotherManagerRemainsLoaded() {
        SecurityData.Account account = new SecurityData.Account(
            1,
            2,
            3,
            4,
            OWNER,
            Collections.singletonMap(PLAYER, SecurityPolicy.of(Permission.BUILD)),
            SecurityPolicy.of(Permission.OPEN));
        NBTTagCompound entry = account.write();
        entry.setString("Id", "remote");
        NBTTagList entries = new NBTTagList();
        entries.appendTag(entry);
        SecurityData data = new SecurityData("test");
        NBTTagCompound saved = new NBTTagCompound();
        saved.setInteger("Version", 1);
        saved.setString("Save", "world");
        saved.setTag("Managers", entries);
        data.readFromNBT(saved);
        SecurityData.Reference ref = new SecurityData.Reference("remote", "world", OWNER);
        SecurityData.Account restored = data.resolve(ref);
        assertEquals(account, restored);
        assertNull(data.resolve(new SecurityData.Reference("remote", "world", OTHER)));
        assertFalse(data.retired(new SecurityData.Reference("remote", "anotherWorld", OWNER)));
        ManagerPolicies policies = new ManagerPolicies();
        policies.add(OWNER, Collections.emptyMap(), SecurityPolicy.of(Permission.OPEN));
        policies.add(restored.owner(), restored.cards(), restored.fallback());
        assertTrue(policies.allows(PLAYER, Permission.BUILD));
        assertFalse(policies.allows(PLAYER, Permission.OPEN));
        assertTrue(policies.allows(OTHER, Permission.OPEN));
        assertTrue(data.retired(new SecurityData.Reference("dismantled", "world", OWNER)));
        NBTTagList invalid = new NBTTagList();
        invalid.appendTag(new NBTTagString("unexpected"));
        entry.setTag("Cards", invalid);
        data.readFromNBT(saved);
        assertNull(data.resolve(ref));
        assertFalse(data.retired(ref));
        saved.setTag("Managers", invalid);
        data.readFromNBT(saved);
        assertFalse(data.retired(ref));
    }
}
