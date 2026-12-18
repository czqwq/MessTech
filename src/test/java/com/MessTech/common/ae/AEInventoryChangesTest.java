package com.MessTech.common.ae;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

import appeng.api.storage.data.IAEStack;

public class AEInventoryChangesTest {

    @Test
    public void preservesSmallChangesAtTheLimitAndSuppressesUnchangedTotals() {
        TestStack old = stack("item:iron", AELargeCount.LONG_MAX.add(BigInteger.TEN));
        TestStack current = stack("item:iron", AELargeCount.LONG_MAX);
        List<TestStack> changes = AEInventoryChanges.between(Arrays.asList(old), Arrays.asList(current));
        assertEquals(1, changes.size());
        assertEquals(
            -10,
            changes.get(0)
                .getStackSize());
        assertNull(AELargeCount.large(changes.get(0)));
        assertEquals(AELargeCount.LONG_MAX.add(BigInteger.TEN), AELargeCount.exact(old));
        assertEquals(AELargeCount.LONG_MAX, AELargeCount.exact(current));
        assertTrue(
            AEInventoryChanges.between(Arrays.asList(old), Arrays.asList(old.copy()))
                .isEmpty());
        assertEquals(
            10,
            AEInventoryChanges.between(Arrays.asList(current), Arrays.asList(old))
                .get(0)
                .getStackSize());
    }

    @Test
    public void saturatesLargeDifferencesSymmetrically() {
        TestStack huge = stack("fluid:water", AELargeCount.LONG_MAX.multiply(BigInteger.valueOf(3)));
        List<TestStack> removed = AEInventoryChanges.between(Arrays.asList(huge), Collections.emptyList());
        List<TestStack> added = AEInventoryChanges.between(Collections.emptyList(), Arrays.asList(huge));
        assertEquals(
            -Long.MAX_VALUE,
            removed.get(0)
                .getStackSize());
        assertEquals(
            Long.MAX_VALUE,
            added.get(0)
                .getStackSize());
        assertNull(AELargeCount.large(removed.get(0)));
        assertNull(AELargeCount.large(added.get(0)));
    }

    @Test
    public void combinesSeparateNetworkContributionsBeforeComparing() {
        List<TestStack> before = Arrays
            .asList(stack("item:iron", AELargeCount.LONG_MAX), stack("item:iron", AELargeCount.LONG_MAX));
        List<TestStack> after = Arrays.asList(
            stack("item:iron", AELargeCount.LONG_MAX.subtract(BigInteger.valueOf(7))),
            stack("item:iron", AELargeCount.LONG_MAX.subtract(BigInteger.valueOf(3))));
        assertEquals(
            -10,
            AEInventoryChanges.between(before, after)
                .get(0)
                .getStackSize());
        assertTrue(
            AEInventoryChanges.between(before, before)
                .isEmpty());
        assertEquals(
            Long.MAX_VALUE,
            before.get(0)
                .getStackSize());
    }

    @Test
    public void includesOrdinaryAddedRemovedAndChangedResources() {
        TestStack huge = stack("fluid:water", AELargeCount.LONG_MAX.add(BigInteger.ONE));
        List<TestStack> before = Arrays.asList(huge, stack("item:iron", BigInteger.valueOf(32)));
        List<TestStack> after = Arrays
            .asList(stack("item:iron", BigInteger.valueOf(25)), stack("item:gold", BigInteger.valueOf(7)));
        List<TestStack> changes = AEInventoryChanges.between(before, after);
        assertEquals(3, changes.size());
        assertEquals(
            -Long.MAX_VALUE,
            changes.get(0)
                .getStackSize());
        assertEquals(
            -7,
            changes.get(1)
                .getStackSize());
        assertEquals(
            7,
            changes.get(2)
                .getStackSize());
    }

    @Test
    public void leavesOrdinarySnapshotsToVanilla() {
        assertNull(
            AEInventoryChanges.between(
                Arrays.asList(stack("item:iron", BigInteger.valueOf(32))),
                Arrays.asList(stack("item:iron", BigInteger.valueOf(25)))));
        assertNull(AEInventoryChanges.<TestStack>between(Collections.emptyList(), Collections.emptyList()));
    }

    public interface TestStack extends IAEStack<TestStack>, IAELargeCount {
    }

    private static TestStack stack(String identity, BigInteger amount) {
        return (TestStack) Proxy.newProxyInstance(
            TestStack.class.getClassLoader(),
            new Class<?>[] { TestStack.class },
            new StackState(identity, amount));
    }

    /** Minimal API double; copying and replacing a quantity follow the patched stack's public contract. */
    private static final class StackState implements InvocationHandler {

        private final String identity;
        private BigInteger amount;

        private StackState(String identity, BigInteger amount) {
            this.identity = identity;
            this.amount = amount;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            switch (method.getName()) {
                case "getStackSize":
                    return AELargeCount.project(amount);
                case "messtech$getLargeCount":
                    return amount.compareTo(AELargeCount.LONG_MAX) > 0 ? amount : null;
                case "setStackSize":
                    amount = BigInteger.valueOf((long) args[0]);
                    return proxy;
                case "copy":
                    return stack(identity, amount);
                case "hashCode":
                    return identity.hashCode();
                case "equals":
                    return args[0] instanceof TestStack
                        && Proxy.getInvocationHandler(args[0]) instanceof StackState other
                        && identity.equals(other.identity);
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        }
    }
}
