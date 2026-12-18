package com.MessTech.common.items;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

import net.minecraft.item.ItemStack;

import appeng.api.config.Actionable;
import appeng.api.storage.data.IAEItemStack;
import appeng.me.storage.ItemCellInventoryHandler;
import appeng.util.item.AEItemStackType;

/** Atomic, single-disk material exchange for machines holding a physical MessTech item disk. */
public final class MTDiskTransaction {

    private MTDiskTransaction() {}

    public static boolean supports(ItemStack disk) {
        if (disk == null || disk.stackSize != 1) return false;
        if (disk.getItem() instanceof MEOreStorageDisk) {
            return disk.getItemDamage() >= 0 && disk.getItemDamage() < MEOreStorageDisk.TYPE_COUNT;
        }
        return disk.getItem() instanceof MEInfiniteDisk infinite && infinite.getKind() == MEInfiniteDisk.Kind.ITEMS;
    }

    /**
     * Both lists contain positive amounts. Removals come from the original stock, never from this call's additions.
     * On the server thread MODULATE revalidates the live UUID and commits before notifying any attached networks.
     * The caller owns the physical slot and must save it after a successful change.
     */
    public static boolean apply(ItemStack disk, Iterable<? extends IAEItemStack> removals,
        Iterable<? extends IAEItemStack> additions, Actionable mode) {
        if (!supports(disk) || removals == null || additions == null || mode == null) return false;
        Function<String, MTDiskContents<IAEItemStack>> open;
        Predicate<IAEItemStack> accepts;
        if (disk.getItem() instanceof MEOreStorageDisk) {
            MEOreDiskSavedData data = MEOreDiskSavedData.get();
            if (data == null) return false;
            open = data::open;
            accepts = stack -> MEOreStorageDiskInventory.accepts(disk, stack);
        } else {
            MEInfiniteDiskData data = MEInfiniteDiskData.get();
            if (data == null) return false;
            open = id -> data.open(id, AEItemStackType.ITEM_STACK_TYPE);
            // Use AE's own partition rules on a copy so a probe cannot assign or edit the physical disk's NBT.
            ItemCellInventoryHandler filter = new ItemCellInventoryHandler(
                new MEInfiniteDiskInventory<IAEItemStack>(disk.copy(), MEInfiniteDisk.Kind.ITEMS, null));
            accepts = stack -> MEInfiniteDiskInventory.accepts(stack) && filter.canAccept(stack);
        }

        String id = MTDiskSavedData.uuid(disk);
        MTDiskContents<IAEItemStack> contents = id.isEmpty() ? null : open.apply(id);
        Map<IAEItemStack, BigInteger> result = plan(contents, removals, additions, accepts);
        if (result == null) return false;
        if (mode == Actionable.MODULATE && !result.isEmpty()) {
            if (contents == null) contents = open.apply(MTDiskSavedData.ensureUuid(disk));
            contents.commit(result);
        }
        return true;
    }

    /** Stage only touched identities. A null result means no changes may be applied. */
    static Map<IAEItemStack, BigInteger> plan(MTDiskContents<IAEItemStack> contents,
        Iterable<? extends IAEItemStack> removals, Iterable<? extends IAEItemStack> additions,
        Predicate<IAEItemStack> accepts) {
        Map<IAEItemStack, BigInteger> result = new LinkedHashMap<>();
        for (IAEItemStack stack : removals) {
            if (contents == null || stack == null || stack.getStackSize() <= 0) return null;
            BigInteger previous = result.get(stack);
            if (previous == null) previous = contents.count(stack);
            BigInteger remaining = previous.subtract(BigInteger.valueOf(stack.getStackSize()));
            if (remaining.signum() < 0) return null;
            result.put(stack.empty(), remaining);
        }
        for (IAEItemStack stack : additions) {
            if (stack == null || stack.getStackSize() <= 0 || !accepts.test(stack)) return null;
            BigInteger previous = result.get(stack);
            if (previous == null) previous = contents == null ? BigInteger.ZERO : contents.count(stack);
            result.put(stack.empty(), previous.add(BigInteger.valueOf(stack.getStackSize())));
        }
        if (contents != null) {
            long types = contents.storedTypes();
            for (Map.Entry<IAEItemStack, BigInteger> entry : result.entrySet()) {
                if (contents.count(entry.getKey())
                    .signum() == 0) types++;
                if (entry.getValue()
                    .signum() == 0) types--;
            }
            if (types > Integer.MAX_VALUE) return null;
        }
        return result;
    }
}
