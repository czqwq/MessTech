/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.world;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidTank;

import org.junit.Test;

public class MachinePortsTest {

    private static final Consumer<ItemStack> NO_OVERFLOW = stack -> fail("unexpected item remainder");

    private final Item card = new Item();
    private final Item other = new Item();
    private final Object owner = new Object();
    private final AtomicBoolean present = new AtomicBoolean(true);
    private final AtomicBoolean stopped = new AtomicBoolean(true);
    private final AtomicInteger saves = new AtomicInteger();

    private final InventoryBasic sockets = new InventoryBasic("computer", false, 14) {

        @Override
        public int getInventoryStackLimit() {
            return 1;
        }

        @Override
        public boolean isItemValidForSlot(int index, ItemStack stack) {
            return index >= 10 && stack.getItem() == card;
        }
    };
    private final InventoryBasic cargo = new InventoryBasic("robot", false, 12);

    private Items.Inventory computer() {
        return Items.machine(sockets, owner, present::get, stopped::get, () -> {
            saves.incrementAndGet();
            ItemStack installed = sockets.getStackInSlot(10);
            if (installed != null) installed.setStackDisplayName("saved");
        });
    }

    @Test
    public void ownerOnlyRequiresMatchingIdentifiedOwners() {
        UUID owner = UUID.randomUUID();
        assertTrue(WorldDevices.ownersMatch(true, owner, UUID.fromString(owner.toString())));
        assertFalse(WorldDevices.ownersMatch(true, owner, UUID.randomUUID()));
        assertFalse(WorldDevices.ownersMatch(true, owner, null));
        assertFalse(WorldDevices.ownersMatch(true, null, owner));
        assertFalse(WorldDevices.ownersMatch(true, null, null));
        assertTrue(WorldDevices.ownersMatch(false, null, null));
    }

    @Test
    public void poweredMachineAllowsQueriesButRejectsAllMutationsBeforeTheFirstRemoval() {
        sockets.setInventorySlotContents(10, new ItemStack(card));
        cargo.setInventorySlotContents(0, new ItemStack(card, 2));
        stopped.set(false);
        Items.Inventory port = computer();
        Items.Inventory supply = Items.internal(cargo);
        assertSame(sockets, port.identity());
        assertSame(owner, port.owner());
        assertEquals(14, port.size());
        assertEquals(1, port.limit(10));
        assertSame(
            card,
            port.peek(10)
                .getItem());
        assertNull(port.extract(10, 1, true));
        assertNull(port.extract(10, 1, false));
        assertFalse(port.rename(10, "new"));
        assertFalse(Items.swap(port, 10, supply, 0, true, NO_OVERFLOW));
        assertEquals(0, Items.transferPhysical(supply, 0, port, 11, 0, 1, NO_OVERFLOW));
        assertEquals(0, Items.transferPhysical(port, 10, supply, 1, 0, 1, NO_OVERFLOW));
        assertEquals(0, saves.get());
        assertFalse(
            sockets.getStackInSlot(10)
                .hasDisplayName());
        assertEquals(2, cargo.getStackInSlot(0).stackSize);
        assertNull(cargo.getStackInSlot(1));
    }

    @Test
    public void extractionSnapshotsSavedCardAndUsesTheHardwareSlotRules() {
        sockets.setInventorySlotContents(10, new ItemStack(card));
        Items.Inventory port = computer();
        Items.Inventory supply = Items.internal(cargo);
        assertEquals(1, Items.transferPhysical(port, 10, supply, 0, 0, 64, NO_OVERFLOW));
        assertEquals(
            "saved",
            cargo.getStackInSlot(0)
                .getDisplayName());
        assertEquals(1, saves.get());
        assertNull(sockets.getStackInSlot(10));
        assertEquals(0, Items.transferPhysical(supply, 0, port, 9, 0, 64, NO_OVERFLOW));
        assertEquals(1, Items.transferPhysical(supply, 0, port, 11, 0, 64, NO_OVERFLOW));
        assertEquals(
            "saved",
            sockets.getStackInSlot(11)
                .getDisplayName());
        cargo.setInventorySlotContents(1, new ItemStack(other));
        assertEquals(0, Items.transferPhysical(supply, 1, port, 10, 0, 1, NO_OVERFLOW));
        cargo.setInventorySlotContents(2, new ItemStack(card, 4));
        assertEquals(1, Items.transferPhysical(supply, 2, port, 10, 0, 4, NO_OVERFLOW));
        assertEquals(3, cargo.getStackInSlot(2).stackSize);
    }

    @Test
    public void startingDuringCardSaveAbortsEvenWhenTheInitialCheckPassed() {
        ItemStack installed = new ItemStack(card);
        sockets.setInventorySlotContents(10, installed);
        Items.Inventory port = Items.machine(sockets, owner, present::get, stopped::get, () -> stopped.set(false));
        assertEquals(0, Items.transferPhysical(port, 10, Items.internal(cargo), 0, 0, 1, NO_OVERFLOW));
        assertSame(installed, sockets.getStackInSlot(10));
        assertNull(cargo.getStackInSlot(0));
    }

    @Test
    public void movingRobotBetweenExtractionAndInsertionReturnsTheStackToTheSource() {
        InventoryBasic supply = new InventoryBasic("source", false, 1) {

            @Override
            public ItemStack decrStackSize(int slot, int count) {
                ItemStack removed = super.decrStackSize(slot, count);
                present.set(false);
                return removed;
            }
        };
        supply.setInventorySlotContents(0, new ItemStack(other, 8));
        Items.Inventory port = Items.machine(cargo, owner, present::get, present::get, null);
        assertEquals(12, port.size());
        assertEquals(0, Items.transferPhysical(Items.internal(supply), 0, port, 0, 0, 3, NO_OVERFLOW));
        assertEquals(8, supply.getStackInSlot(0).stackSize);
        assertNull(cargo.getStackInSlot(0));
        assertEquals(0, port.size());
        assertEquals(0, port.physicalSize());
        assertThrows(IllegalArgumentException.class, () -> port.peek(0));
    }

    @Test
    public void robotTankExposesOnePhysicalCapacityAndBecomesUnavailableAfterRemoval() {
        FluidTank tank = new FluidTank(12_000);
        Fluids.Tank port = new Fluids.Tank(tank, present::get, () -> fail("no committed changes"));
        assertSame(tank, port.identity());
        assertEquals(1, port.size());
        assertEquals(12_000, port.info(0).capacity);
        assertThrows(IllegalArgumentException.class, () -> port.info(1));
        present.set(false);
        assertEquals(0, port.size());
        assertThrows(IllegalArgumentException.class, () -> port.info(0));
        assertNull(port.drain(1000, null, true));
    }
}
