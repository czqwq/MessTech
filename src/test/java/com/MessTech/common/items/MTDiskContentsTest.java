package com.MessTech.common.items;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

import com.MessTech.common.ae.AEInventoryChanges;
import com.MessTech.common.ae.AELargeCount;
import com.MessTech.common.ae.IAELargeCount;
import com.MessTech.common.machine.AIC.assembly.AssemblyMETransaction;

import appeng.api.config.Actionable;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEItemStack;

public class MTDiskContentsTest {

    @Test
    public void keepsMissingEntriesAndOnlyReencodesChangedDisks() {
        NBTTagCompound missing = new NBTTagCompound();
        missing.setString("name", "missing");
        missing.setString("messtechExactCount", "9223372036854775812");
        NBTTagList list = new NBTTagList();
        list.appendTag(missing);
        NBTTagCompound disks = new NBTTagCompound();
        disks.setTag("one:item", list);
        NBTTagCompound root = new NBTTagCompound();
        root.setTag("disks", disks);
        MEInfiniteDiskData data = new MEInfiniteDiskData();
        data.readFromNBT(root);
        AtomicInteger decodes = new AtomicInteger();
        MTDiskContents<IAEItemStack> index = data.index("one:item", tag -> {
            decodes.incrementAndGet();
            return null;
        });
        assertSame(index, data.index("one:item", tag -> item("other", 0)));
        assertEquals(1, decodes.get());
        assertFalse(data.isDirty());
        IAEItemStack iron = item("iron", 1);
        index.change(iron, Long.MAX_VALUE, null);
        index.change(iron, 5, null);
        assertTrue(data.isDirty());
        assertEquals(Long.MAX_VALUE, index.storedCount());
        assertEquals(AELargeCount.LONG_MAX.add(BigInteger.valueOf(5)), AELargeCount.exact(index.available(iron)));
        data.writeToNBT(root);
        NBTTagList saved = disks.getTagList("one:item", 10);
        assertEquals(2, saved.tagCount());
        assertEquals(missing, saved.getCompoundTagAt(1));
        data.writeToNBT(root);
        assertSame(saved, disks.getTagList("one:item", 10));
        data.readFromNBT(root);
        index = data.index("one:item", tag -> "missing".equals(tag.getString("name")) ? null : item("iron", 0));
        index.change(iron, -Long.MAX_VALUE, null);
        assertEquals(5, index.storedCount());
        assertEquals(2, index.storedTypes());
        index.change(iron, -5, null);
        data.writeToNBT(root);
        assertEquals(
            missing,
            disks.getTagList("one:item", 10)
                .getCompoundTagAt(0));
    }

    @Test
    public void validatesAllTypesBeforeApplyingOneBatch() {
        AtomicInteger dirty = new AtomicInteger();
        MTDiskContents<IAEItemStack> index = new MTDiskContents<>(
            "test",
            new NBTTagList(),
            tag -> null,
            dirty::incrementAndGet);
        IAEItemStack iron = item("iron", 3);
        IAEItemStack gold = item("gold", 1);
        index.change(iron, 5, null);
        assertNull(MTDiskTransaction.plan(index, Arrays.asList(iron, iron), Arrays.asList(iron), s -> true));
        assertNull(MTDiskTransaction.plan(index, Arrays.asList(iron), Arrays.asList(iron, gold), s -> !s.equals(gold)));
        assertEquals(BigInteger.valueOf(5), index.count(iron));
        assertEquals(1, dirty.get());
        Map<IAEItemStack, BigInteger> next = MTDiskTransaction
            .plan(index, Arrays.asList(iron, item("iron", 2)), Arrays.asList(gold, gold), s -> true);
        assertNotNull(next);
        assertEquals(BigInteger.valueOf(5), index.count(iron));
        index.commit(next);
        assertNull(index.available(iron));
        assertEquals(BigInteger.valueOf(2), index.count(gold));
        assertEquals(2, dirty.get());
        assertEquals(1, index.storedTypes());
    }

    @Test
    public void treatsAnExtendedRequestAsOneLongAndSkipsHashingOrdinarySnapshots() {
        IAEItemStack large = item("iron", Long.MAX_VALUE);
        ((IAELargeCount) large).messtech$setExactCount(AELargeCount.LONG_MAX.add(BigInteger.TEN));
        Map<IAEItemStack, BigInteger> result = MTDiskTransaction
            .plan(null, Collections.emptyList(), Arrays.asList(large), s -> true);
        assertEquals(AELargeCount.LONG_MAX, result.get(large));
        assertNull(AEInventoryChanges.between(Arrays.asList(item("no-hash", 100)), Collections.emptyList()));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void failedAssemblyReturnsOnlyRealWithdrawalsAndBuffersRejectedRefunds() {
        AtomicInteger returned = new AtomicInteger();
        IMEInventory<IAEItemStack> inventory = (IMEInventory<IAEItemStack>) Proxy.newProxyInstance(
            getClass().getClassLoader(),
            new Class<?>[] { IMEInventory.class },
            (proxy, method, args) -> {
                assertEquals("injectItems", method.getName());
                assertSame(Actionable.MODULATE, args[1]);
                IAEItemStack refund = (IAEItemStack) args[0];
                if (refund.equals(item("gold", 1))) throw new IllegalStateException("grid offline");
                long accepted = Math.min(2, refund.getStackSize());
                returned.addAndGet((int) accepted);
                return accepted == refund.getStackSize() ? null : refund.setStackSize(refund.getStackSize() - accepted);
            });
        IAEItemStack iron = item("iron", 5);
        IAEItemStack gold = item("gold", 1);
        try (AssemblyMETransaction transaction = new AssemblyMETransaction()) {
            AssemblyMETransaction.record(inventory, iron, null);
            AssemblyMETransaction.record(inventory, gold, null);
            AssemblyMETransaction.record(inventory, null, null);
            iron.setStackSize(0);
            var pending = transaction.rollback();
            assertEquals(2, returned.get());
            assertEquals(3L, pending.amount(iron));
            assertEquals(1L, pending.amount(gold));
        }
        try (AssemblyMETransaction successful = new AssemblyMETransaction()) {
            AssemblyMETransaction.record(inventory, gold, null);
        }
        assertEquals(2, returned.get());
    }

    private static IAEItemStack item(String name, long amount) {
        return new Entry(name, BigInteger.valueOf(amount)).stack();
    }

    /** AE identifies item stacks by their definition independently of quantity. */
    private static final class Entry implements InvocationHandler {

        private final String name;
        private BigInteger amount;

        private Entry(String name, BigInteger amount) {
            this.name = name;
            this.amount = amount;
        }

        private IAEItemStack stack() {
            return (IAEItemStack) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] { IAEItemStack.class, IAELargeCount.class },
                this);
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            switch (method.getName()) {
                case "getStackSize":
                    return AELargeCount.project(amount);
                case "setStackSize":
                    amount = BigInteger.valueOf((long) args[0]);
                    return proxy;
                case "reset":
                    amount = BigInteger.ZERO;
                    return proxy;
                case "empty":
                    return item(name, 0);
                case "copy":
                    return new Entry(name, amount).stack();
                case "hashCode":
                    if ("no-hash".equals(name)) throw new AssertionError("ordinary snapshot built a map");
                    return name.hashCode();
                case "equals":
                    return args[0] instanceof IAEItemStack && Proxy.getInvocationHandler(args[0]) instanceof Entry other
                        && other.name.equals(name);
                case "messtech$getLargeCount":
                    return amount.compareTo(AELargeCount.LONG_MAX) > 0 ? amount : null;
                case "messtech$setExactCount":
                    amount = (BigInteger) args[0];
                    return null;
                case "writeToNBT":
                    ((NBTTagCompound) args[0]).setString("name", name);
                    return null;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        }
    }
}
