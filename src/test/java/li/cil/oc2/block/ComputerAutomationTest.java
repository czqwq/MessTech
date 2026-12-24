/* SPDX-License-Identifier: MIT */

package li.cil.oc2.block;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.client.multiplayer.ChunkProviderClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityHopper;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.IChunkProvider;

import org.junit.After;
import org.junit.Test;

import li.cil.oc2.Config;
import li.cil.oc2.item.HardwareItem;

public class ComputerAutomationTest {

    private final boolean original = Config.ownerOnly;
    private final Room room = new Room();
    private final ComputerTile computer = room.place(new ComputerTile());
    private final ItemStack ram = new ItemStack(new HardwareItem("memory_small"));

    @After
    public void restoreConfig() {
        Config.ownerOnly = original;
    }

    @Test
    public void anonymousInventoryHasNoAccessWhenOwnerProtectionIsEnabled() {
        Config.ownerOnly = true;
        computer.hardware()
            .setInventorySlotContents(1, ram);
        assertHidden();
        computer.setInventorySlotContents(1, null);
        assertSame(
            ram,
            computer.hardware()
                .getStackInSlot(1));
    }

    @Test
    public void anUnprotectedCaseStillChecksSlotTypeSizeAndPower() {
        Config.ownerOnly = false;
        assertEquals(14, computer.getSizeInventory());
        int[] slots = computer.getAccessibleSlotsFromSide(1);
        assertEquals(14, slots.length);
        slots[0] = 100;
        assertEquals(0, computer.getAccessibleSlotsFromSide(1)[0]);
        assertEquals(0, computer.getAccessibleSlotsFromSide(-1).length);
        assertFalse(computer.canInsertItem(0, ram, 1));
        assertFalse(computer.canInsertItem(1, ram, 6));
        assertTrue(computer.canInsertItem(1, ram, 1));
        computer.setInventorySlotContents(0, ram);
        assertNull(computer.getStackInSlot(0));
        ItemStack tooMany = ram.copy();
        tooMany.stackSize = 2;
        computer.setInventorySlotContents(1, tooMany);
        assertNull(computer.getStackInSlot(1));
        assertEquals(2, tooMany.stackSize);
        computer.setInventorySlotContents(1, ram);
        assertFalse(computer.canInsertItem(1, ram, 1));
        assertTrue(computer.canExtractItem(1, ram, 0));
        assertSame(ram, computer.getStackInSlot(1));
        assertSame(ram, computer.decrStackSize(1, 1));
        assertNull(computer.decrStackSize(1, 1));
        computer.setInventorySlotContents(1, ram);
        computer.machine()
            .start();
        assertHidden();
        assertSame(
            ram,
            computer.hardware()
                .getStackInSlot(1));
    }

    @Test
    public void staleTileAndClientNeverExposeTheRealHardware() {
        Config.ownerOnly = false;
        computer.hardware()
            .setInventorySlotContents(1, ram);
        room.isRemote = true;
        assertHidden();
        room.isRemote = false;
        room.restoringBlockSnapshots = true;
        assertHidden();
        room.restoringBlockSnapshots = false;
        room.target = new ComputerTile();
        assertHidden();
        assertSame(
            ram,
            computer.hardware()
                .getStackInSlot(1));
    }

    @Test
    public void protectedDrivesStillKeepTheirRealMediaForAuthorizedAccessAndBreak() {
        Config.ownerOnly = true;
        for (String kind : new String[] { "disk_drive", "flash_drive" }) {
            DeviceTile drive = room.place(new DeviceTile(kind));
            IInventory slot = drive.driveInventory();
            ItemStack disk = new ItemStack(new HardwareItem("disk_drive".equals(kind) ? "floppy" : "flash_memory"));
            assertSame(slot, drive.driveInventory());
            assertEquals(1, slot.getSizeInventory());
            assertSame(disk, TileEntityHopper.func_145889_a(drive, disk, 1));
            assertNull(slot.getStackInSlot(0));
            drive.setInventorySlotContents(0, disk);
            assertNull(slot.getStackInSlot(0));
            slot.setInventorySlotContents(0, disk);
            assertTrue(drive.active());
            assertEquals(0, drive.getSizeInventory());
            assertNull(drive.getStackInSlot(0));
            assertFalse(drive.isItemValidForSlot(0, disk));
            assertNull(drive.decrStackSize(0, 1));
            assertNull(drive.getStackInSlotOnClosing(0));
            drive.setInventorySlotContents(0, null);
            assertSame(disk, slot.getStackInSlot(0));
            assertSame(disk, slot.decrStackSize(0, 1));
            assertFalse(drive.active());
            slot.setInventorySlotContents(0, disk);
            assertSame(disk, drive.removeMediumOnBreak());
            assertNull(drive.removeMediumOnBreak());
        }
    }

    @Test
    public void survivalSwapReturnsTheOldMediumToTheConsumedSlotEvenWithAFullInventory() {
        Config.ownerOnly = true;
        for (String kind : new String[] { "disk_drive", "flash_drive" }) {
            DeviceTile drive = room.place(new DeviceTile(kind));
            IInventory slot = drive.driveInventory();
            InventoryPlayer inventory = new InventoryPlayer(null);
            Arrays.fill(inventory.mainInventory, ram);
            inventory.currentItem = 4;
            ItemStack old = new ItemStack(new HardwareItem("disk_drive".equals(kind) ? "floppy" : "flash_memory"));
            old.setTagCompound(new NBTTagCompound());
            old.getTagCompound()
                .setString("oc2:blob", "old");
            ItemStack held = old.copy();
            held.getTagCompound()
                .setString("oc2:blob", "next");
            inventory.setInventorySlotContents(4, held);
            slot.setInventorySlotContents(0, old);
            List<ItemStack> dropped = new ArrayList<>();
            assertNull(DeviceBlock.changeMedium(slot, inventory, held, false, dropped::add));
            assertTrue(drive.active());
            assertSame(old, inventory.getCurrentItem());
            assertEquals(
                "old",
                old.getTagCompound()
                    .getString("oc2:blob"));
            ItemStack inserted = slot.getStackInSlot(0);
            assertNotSame(held, inserted);
            assertNotSame(held.getTagCompound(), inserted.getTagCompound());
            assertEquals(
                "next",
                inserted.getTagCompound()
                    .getString("oc2:blob"));
            assertTrue(dropped.isEmpty());
            assertNull(DeviceBlock.changeMedium(slot, inventory, null, false, dropped::add));
            assertFalse(drive.active());
            assertEquals(List.of(inserted), dropped);
            assertSame(old, inventory.getCurrentItem());
        }
    }

    @Test
    public void creativeSwapAndEjectionRequireRoomForThePreviousMedium() {
        IInventory slot = room.place(new DeviceTile("disk_drive"))
            .driveInventory();
        InventoryPlayer inventory = new InventoryPlayer(null);
        Arrays.fill(inventory.mainInventory, ram);
        ItemStack held = new ItemStack(new HardwareItem("floppy"));
        inventory.setInventorySlotContents(0, held);
        List<ItemStack> dropped = new ArrayList<>();
        assertNull(DeviceBlock.changeMedium(slot, inventory, held, true, dropped::add));
        ItemStack old = slot.getStackInSlot(0);
        assertNotSame(held, old);
        for (ItemStack replacement : new ItemStack[] { held, null }) {
            assertEquals(
                "message.oc2.media_no_space",
                DeviceBlock.changeMedium(slot, inventory, replacement, true, dropped::add));
            assertSame(old, slot.getStackInSlot(0));
            assertSame(held, inventory.getCurrentItem());
        }
        inventory.setInventorySlotContents(8, null);
        assertNull(DeviceBlock.changeMedium(slot, inventory, held, true, dropped::add));
        assertSame(held, inventory.getCurrentItem());
        assertSame(old, inventory.getStackInSlot(8));
        assertNotSame(held, slot.getStackInSlot(0));
        assertNotSame(old, slot.getStackInSlot(0));
        assertTrue(dropped.isEmpty());
    }

    @Test
    public void aRefusedDriveWriteKeepsTheOriginalAndTheReplacement() {
        ItemStack old = new ItemStack(new HardwareItem("floppy"));
        InventoryBasic slot = new InventoryBasic("drive", false, 1) {

            @Override
            public void setInventorySlotContents(int index, ItemStack stack) {
                if (stack == old) super.setInventorySlotContents(index, stack);
            }
        };
        slot.setInventorySlotContents(0, old);
        InventoryPlayer inventory = new InventoryPlayer(null);
        ItemStack held = old.copy();
        inventory.setInventorySlotContents(0, held);
        List<ItemStack> dropped = new ArrayList<>();
        for (ItemStack replacement : new ItemStack[] { held, null }) {
            assertEquals(
                "message.oc2.media_write_failed",
                DeviceBlock.changeMedium(slot, inventory, replacement, false, dropped::add));
            assertSame(old, slot.getStackInSlot(0));
            assertSame(held, inventory.getCurrentItem());
            assertFalse(inventory.inventoryChanged);
            assertTrue(dropped.isEmpty());
        }
    }

    @Test
    public void unprotectedDrivesSupportHoppersButHideStaleAndClientInventories() {
        Config.ownerOnly = false;
        DeviceTile drive = room.place(new DeviceTile("disk_drive"));
        ItemStack disk = new ItemStack(new HardwareItem("floppy"));
        assertEquals(1, drive.getSizeInventory());
        assertFalse(drive.isItemValidForSlot(0, new ItemStack(new HardwareItem("flash_memory"))));
        assertFalse(drive.isItemValidForSlot(1, disk));
        ItemStack oversized = disk.copy();
        oversized.stackSize = 2;
        drive.setInventorySlotContents(0, oversized);
        assertNull(drive.getStackInSlot(0));
        assertNull(TileEntityHopper.func_145889_a(drive, disk, 1));
        assertSame(disk, drive.getStackInSlot(0));
        assertSame(disk, drive.decrStackSize(0, 1));
        drive.setInventorySlotContents(0, disk);
        room.isRemote = true;
        assertNull(drive.getStackInSlot(0));
        room.isRemote = false;
        room.captureBlockSnapshots = true;
        assertNull(drive.decrStackSize(0, 1));
        room.captureBlockSnapshots = false;
        room.restoringBlockSnapshots = true;
        assertNull(drive.getStackInSlotOnClosing(0));
        room.restoringBlockSnapshots = false;
        room.place(new DeviceTile("disk_drive"));
        assertEquals(0, drive.getSizeInventory());
        drive.setInventorySlotContents(0, null);
        assertSame(
            disk,
            drive.driveInventory()
                .getStackInSlot(0));
    }

    private void assertHidden() {
        assertEquals(0, computer.getSizeInventory());
        assertEquals(0, computer.getAccessibleSlotsFromSide(2).length);
        assertNull(computer.getStackInSlot(1));
        assertFalse(computer.canInsertItem(1, ram, 1));
        assertFalse(computer.canExtractItem(1, ram, 0));
        assertNull(computer.decrStackSize(1, 1));
    }

    private static final class Room extends World {

        DeviceTile target;

        Room() {
            super(
                null,
                "case",
                new WorldProviderSurface(),
                new WorldSettings(0, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT),
                new Profiler());
            chunkProvider = createChunkProvider();
        }

        <T extends DeviceTile> T place(T tile) {
            target = tile;
            target.yCoord = 64;
            target.setWorldObj(this);
            return tile;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            return target;
        }

        @Override
        public Entity getEntityByID(int id) {
            return null;
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return new ChunkProviderClient(this);
        }

        @Override
        protected int func_152379_p() {
            return 0;
        }
    }
}
