package com.refinedmods.refinedstorage.legacy.menu;

import static org.junit.Assert.*;

import java.io.IOException;
import java.util.Arrays;
import java.util.Random;

import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class MenuPolicyTest {

    @Test
    public void numberKeysRespectSlotAndItemLimitsWithoutBlockingVanillaExtraction() {
        Slot single = new Slot(new InventoryBasic("disk", false, 1), 0, 0, 0) {

            @Override
            public int getSlotStackLimit() {
                return 1;
            }
        };
        ItemStack stack = new ItemStack(new Item(), 16);
        assertFalse(RSContainer.allowsHotbarTransfer(single, stack, false));
        assertTrue(RSContainer.allowsHotbarTransfer(single, null, false));
        assertTrue(RSContainer.allowsHotbarTransfer(single, new ItemStack(new Item()), false));
        single.putStack(new ItemStack(new Item()));
        assertFalse(RSContainer.allowsHotbarTransfer(single, stack, true));
        assertTrue(RSContainer.allowsHotbarTransfer(single, stack, false));
        Slot regular = new Slot(new InventoryBasic("bag", false, 1), 0, 0, 0);
        assertFalse(RSContainer.allowsHotbarTransfer(regular, new ItemStack(new Item().setMaxStackSize(1), 2), true));
    }

    @Test
    public void terminalChargeAndDiskIdentityAreIndependent() {
        ItemStack stack = new ItemStack(new Item());
        assertNull(RSMenu.diskTag(stack));
        NBTTagCompound tag = new NBTTagCompound();
        NBTTagCompound disk = new NBTTagCompound();
        disk.setString("item", "refinedstorage:1k_storage_disk");
        tag.setTag("Disk", disk);
        stack.setTagCompound(tag);
        NBTBase saved = RSMenu.diskTag(stack)
            .copy();
        tag.setLong("rsEnergy", 1234);
        assertEquals(saved, RSMenu.diskTag(stack.copy()));
        disk.setString("item", "refinedstorage:4k_storage_disk");
        assertNotEquals(saved, RSMenu.diskTag(stack));
        tag.removeTag("Disk");
        assertNull(RSMenu.diskTag(stack));
    }

    @Test
    public void nestedItemsHaveHeadroomForTheFirstMount() {
        byte[] random = new byte[26 * 1024];
        new Random(11).nextBytes(random);
        ItemStack candidate = new ItemStack(new Item());
        candidate.setTagCompound(new NBTTagCompound());
        candidate.getTagCompound()
            .setByteArray("disk", random);
        assertTrue(RSContainer.fitsVanilla(candidate));
        assertFalse(RSContainer.fitsVanilla(candidate, 24 * 1024));
    }

    @Test
    public void multipleFramesPreserveTheEntireMenuPayloadAndOffset() throws IOException {
        NBTTagCompound tag = new NBTTagCompound();
        byte[] random = new byte[MenuPackets.PART * 2 + 19];
        new Random(17).nextBytes(random);
        tag.setByteArray("settings", random);
        byte[] raw = MenuNbt.encode(tag, MenuNbt.REQUEST_LIMIT);
        byte[] packed = MenuNbt.pack(raw);
        assertTrue(packed.length > MenuPackets.PART * 2);
        byte[] assembled = new byte[packed.length];
        for (int offset = 0; offset < packed.length; offset += MenuPackets.PART) {
            MenuPackets.Request request = new MenuPackets.Request();
            request.session = 0x7fffff01;
            request.window = 100;
            request.sequence = 20;
            request.expected = raw.length;
            request.total = packed.length;
            request.offset = offset;
            request.bytes = packed;
            request.action = "settings";
            ByteBuf buffer = Unpooled.buffer();
            try {
                request.toBytes(buffer);
                assertTrue(buffer.readableBytes() < Short.MAX_VALUE);
                MenuPackets.Request copy = new MenuPackets.Request();
                copy.fromBytes(buffer);
                assertEquals(request.session, copy.session);
                assertEquals(request.window, copy.window);
                assertEquals(request.sequence, copy.sequence);
                assertEquals(request.action, copy.action);
                assertEquals(offset, copy.offset);
                assertNotNull(copy.bytes);
                System.arraycopy(copy.bytes, 0, assembled, copy.offset, copy.bytes.length);
            } finally {
                buffer.release();
            }
        }
        assertEquals(tag, MenuNbt.decode(assembled, raw.length, MenuNbt.REQUEST_LIMIT));
    }

    @Test
    public void compressedPayloadMustMatchItsDeclaredSize() throws IOException {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setByteArray("preview", new byte[48 * 1024]);
        byte[] raw = MenuNbt.encode(tag, MenuNbt.UPDATE_LIMIT);
        byte[] packed = MenuNbt.pack(raw);
        assertTrue(packed.length < raw.length);
        assertEquals(tag, MenuNbt.decode(packed, raw.length, MenuNbt.UPDATE_LIMIT));
        try {
            MenuNbt.decode(Arrays.copyOf(packed, packed.length - 1), raw.length, MenuNbt.UPDATE_LIMIT);
            fail("Truncated preview was accepted");
        } catch (IOException expected) {
            // A partial frame must never become a valid menu update.
        }
    }
}
