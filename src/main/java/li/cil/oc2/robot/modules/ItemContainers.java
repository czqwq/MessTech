/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import java.util.function.Function;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.device.world.WorldDevices;

/** OC inventory providers write to their container stack on markDirty. Commit it together with the cargo. */
final class ItemContainers {

    private ItemContainers() {}

    static int size(IInventory inventory) {
        if (inventory == null || inventory instanceof InventoryPlayer || inventory instanceof TileEntity) return 0;
        return Math.max(0, inventory.getSizeInventory());
    }

    /**
     * Native OC2 specifies a cargo slot and searches the container. OC1 specifies a container slot and searches
     * cargo. The physical container is always excluded from both the search and any overflow insertion.
     */
    static int transfer(IInventory cargo, int inventorySlot, int cargoSlot, int slot, int count, boolean into,
        int selected, Function<ItemStack, IInventory> open) {
        int length = cargo.getSizeInventory();
        RobotModule.checkSlot(inventorySlot, length);
        boolean nativeMove = slot == -1;
        if (nativeMove) RobotModule.checkSlot(cargoSlot, length);
        if (count <= 0 || inventorySlot == cargoSlot) return 0;
        ItemStack original = cargo.getStackInSlot(inventorySlot);
        if (original == null || original.stackSize != 1) {
            if (nativeMove) throw new IllegalArgumentException("select one container");
            return 0;
        }

        Cargo changes = new Cargo(cargo);
        ItemStack stack = original.copy();
        IInventory container = open.apply(stack);
        // A database exposes zero-limit ghost stacks. Never turn its samples into real items.
        if (container == cargo || size(container) == 0 || container.getInventoryStackLimit() <= 0) {
            if (nativeMove) throw new IllegalArgumentException("no physical item inventory");
            return 0;
        }
        int slots = container.getSizeInventory();
        if (!nativeMove) RobotModule.checkSlot(slot, slots);
        // A provider returning a shared inventory for both copies is not safe to stage.
        if (slots > 65_536 || open.apply(original.copy()) == container) return 0;
        ItemStack[] before = new ItemStack[slots];
        for (int i = 0; i < slots; i++) before[i] = RobotModule.copy(container.getStackInSlot(i));
        ItemStack initial = stack.copy();
        IInventory staged = new InventoryBasic("oc2", false, length);
        for (int i = 0; i < length; i++) {
            if (i != inventorySlot) staged.setInventorySlotContents(i, RobotModule.copy(cargo.getStackInSlot(i)));
        }
        int moved;
        if (nativeMove) {
            moved = into ? WorldDevices.moveStaged(staged, cargoSlot, container, -1, count)
                : WorldDevices.moveStaged(container, -1, staged, cargoSlot, count);
        } else {
            moved = into ? drop(staged, container, slot, count)
                : suck(staged, container, slot, count, inventorySlot, selected);
        }
        if (moved <= 0) return 0;
        container.markDirty();
        // A provider that did not persist its changed contents would duplicate an extraction or void an insertion.
        ItemStack exchanged = exchangedItem(cargo, staged, inventorySlot, into ? -moved : moved);
        if (exchanged == null || stack.stackSize != 1
            || stack.getItem() != original.getItem()
            || ItemStack.areItemStacksEqual(initial, stack)
            || !persisted(before, container, open.apply(stack.copy()), exchanged, into ? moved : -moved)) return 0;
        for (int i = 0; i < length; i++) {
            changes.set(i, i == inventorySlot ? stack : staged.getStackInSlot(i));
        }
        return changes.commit() ? moved : 0;
    }

    /** A split extraction can change several cargo slots, but only one item type and tag may move. */
    private static ItemStack exchangedItem(IInventory cargo, IInventory staged, int inventorySlot, int delta) {
        ItemStack exchanged = null;
        for (int i = 0; i < cargo.getSizeInventory(); i++) {
            if (i == inventorySlot) continue;
            ItemStack old = cargo.getStackInSlot(i);
            ItemStack current = staged.getStackInSlot(i);
            if (ItemStack.areItemStacksEqual(old, current)) continue;
            if (old != null && current != null && !RobotModule.same(old, current)) return null;
            ItemStack item = old == null ? current : old;
            if (exchanged != null && !RobotModule.same(exchanged, item)) return null;
            exchanged = item;
            delta -= (current == null ? 0 : current.stackSize) - (old == null ? 0 : old.stackSize);
        }
        return delta == 0 ? exchanged : null;
    }

    /** A provider may update only a timestamp or forget to save another slot. Check the actual round trip. */
    private static boolean persisted(ItemStack[] before, IInventory staged, IInventory saved, ItemStack exchanged,
        int delta) {
        if (saved == staged || size(saved) != before.length || size(staged) != before.length) return false;
        boolean found = false;
        for (int i = 0; i < before.length; i++) {
            ItemStack current = RobotModule.copy(staged.getStackInSlot(i));
            if (!ItemStack.areItemStacksEqual(current, RobotModule.copy(saved.getStackInSlot(i)))) return false;
            ItemStack old = before[i];
            if (ItemStack.areItemStacksEqual(old, current)) continue;
            if (found || old != null && !RobotModule.same(old, exchanged)
                || current != null && !RobotModule.same(current, exchanged)) return false;
            if ((current == null ? 0 : current.stackSize) - (old == null ? 0 : old.stackSize) != delta) return false;
            found = true;
        }
        return found;
    }

    private static int drop(IInventory cargo, IInventory container, int slot, int count) {
        // OC1's extractAnyFromInventory uses inventory order and stops after the first successful stack.
        for (int i = 0; i < cargo.getSizeInventory(); i++) {
            ItemStack item = cargo.getStackInSlot(i);
            if (item == null || container instanceof ISidedInventory sided
                && !sided.canInsertItem(slot, item, ForgeDirection.UNKNOWN.ordinal())) continue;
            int moved = WorldDevices.moveStaged(cargo, i, container, slot, count);
            if (moved > 0) return moved;
        }
        return 0;
    }

    private static int suck(IInventory cargo, IInventory container, int slot, int count, int inventorySlot,
        int selected) {
        ItemStack item = RobotModule.copy(container.getStackInSlot(slot));
        if (item == null || container instanceof ISidedInventory sided
            && !sided.canExtractItem(slot, item, ForgeDirection.UNKNOWN.ordinal())) return 0;
        int limit = Math.min(count, Math.min(item.stackSize, item.getMaxStackSize()));
        int moved = 0;
        int size = cargo.getSizeInventory();
        // OC1 tries the selected slot first, then merges before falling back to other empty slots.
        for (int pass = 0; pass < 3 && moved < limit; pass++) {
            for (int i = 0; i < (pass == 0 ? 1 : size); i++) {
                int target = (selected + i) % size;
                if (target == inventorySlot || pass != 0 && target == selected) continue;
                ItemStack existing = cargo.getStackInSlot(target);
                if (pass == 1 && existing == null || pass == 2 && existing != null) continue;
                if (!RobotModule.same(item, container.getStackInSlot(slot))) return moved;
                moved += WorldDevices.moveStaged(container, slot, cargo, target, limit - moved);
                if (moved >= limit) return moved;
            }
        }
        return moved;
    }
}
