package com.refinedmods.refinedstorage.legacy;

import java.io.IOException;
import java.util.Arrays;
import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.legacy.power.RSEnergy;
import com.refinedmods.refinedstorage.legacy.storage.RSStorage;

/** Three deliberately separate data formats for chunk saves, copied configuration and client rendering. */
final class RSNodeData {

    private RSNodeData() {}

    static void write(RSNode node, ItemStack[] inventory, NBTTagCompound out) {
        out.setString("Device", node.id);
        out.setByte("Facing", (byte) node.facing);
        out.setByte("Roll", (byte) node.roll);
        out.setByte("Color", (byte) node.color);
        if (node.owner != null) {
            out.setLong("OwnerMost", node.owner.getMostSignificantBits());
            out.setLong("OwnerLeast", node.owner.getLeastSignificantBits());
            out.setString("OwnerName", node.ownerName);
        }
        if (node.signal) out.setBoolean("Signal", true);
        if (node.energy != 0) out.setLong("Energy", node.energy);
        if (!node.data.hasNoTags()) out.setTag("State", node.data.copy());
        writeConfig(node, out);
        NBTTagList slots = new NBTTagList();
        for (int i = 0; i < inventory.length; i++) {
            ItemStack stack = inventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            RSKey key = RSKey.of(stack);
            NBTTagCompound slot = new NBTTagCompound();
            slot.setByte("Slot", (byte) i);
            slot.setInteger("Size", stack.stackSize);
            if (key != null) slot.setTag("Key", key.write());
            else slot.setTag("Stack", stack.writeToNBT(new NBTTagCompound()));
            slots.appendTag(slot);
        }
        if (slots.tagCount() > 0) out.setTag("Items", slots);
    }

    static void read(RSNode node, ItemStack[] inventory, NBTTagCompound in) {
        readOrientation(node, in);
        node.owner = in.hasKey("OwnerMost") && in.hasKey("OwnerLeast")
            ? new UUID(in.getLong("OwnerMost"), in.getLong("OwnerLeast"))
            : null;
        node.ownerName = in.getString("OwnerName");
        node.signal = node.is("detector") && in.getBoolean("Signal");
        node.energy = Math.max(0, in.getLong("Energy"));
        replace(node.data, in.getCompoundTag("State"));
        readConfig(node, in);
        NBTTagList slots = in.getTagList("Items", NBT.TAG_COMPOUND);
        for (int i = 0; i < slots.tagCount(); i++) {
            NBTTagCompound slot = slots.getCompoundTagAt(i);
            int index = slot.getByte("Slot");
            if (index < 0 || index >= inventory.length) continue;
            RSKey key = RSKey.read(slot.getCompoundTag("Key"));
            int size = slot.getInteger("Size");
            if (key != null && !key.isFluid() && size > 0) inventory[index] = key.item(size);
            else if (slot.hasKey("Stack"))
                inventory[index] = ItemStack.loadItemStackFromNBT(slot.getCompoundTag("Stack"));
            else RefinedStorage.LOG.warn(
                "Unavailable item in {} slot {} at {}, {}, {}",
                node.id,
                index,
                node.xCoord,
                node.yCoord,
                node.zCoord);
        }
    }

    static void writeConfig(RSNode node, NBTTagCompound out) {
        out.setInteger("Priority", node.priority);
        out.setByte("Redstone", (byte) node.redstone);
        out.setTag("Options", node.config.copy());
        NBTTagList filters = new NBTTagList();
        for (int i = 0; i < node.filterSlots(); ++i) {
            RSKey key = node.filters[i];
            if (key == null && node.amounts[i] == 1) continue;
            NBTTagCompound filter = new NBTTagCompound();
            filter.setByte("Slot", (byte) i);
            if (key != null) filter.setTag("Key", key.write());
            filter.setLong("Amount", node.amounts[i]);
            filters.appendTag(filter);
        }
        out.setTag("Filters", filters);
    }

    static void readConfig(RSNode node, NBTTagCompound in) {
        node.priority = in.getInteger("Priority");
        int mode = in.getByte("Redstone");
        node.redstone = mode < 0 || mode > 2 ? 0 : mode;
        if (in.hasKey("Options", NBT.TAG_COMPOUND)) replace(node.config, in.getCompoundTag("Options"));
        Arrays.fill(node.filters, null);
        Arrays.fill(node.amounts, 1);
        NBTTagList filters = in.getTagList("Filters", NBT.TAG_COMPOUND);
        for (int i = 0; i < filters.tagCount(); i++) {
            NBTTagCompound filter = filters.getCompoundTagAt(i);
            int index = filter.getByte("Slot");
            if (index < 0 || index >= node.filterSlots()) continue;
            node.filters[index] = RSKey.read(filter.getCompoundTag("Key"));
            node.amounts[index] = Math.max(0, filter.getLong("Amount"));
        }
    }

    private static void replace(NBTTagCompound target, NBTTagCompound source) {
        target.func_150296_c()
            .clear();
        for (String key : source.func_150296_c()) target.setTag(
            key,
            source.getTag(key)
                .copy());
    }

    static NBTTagCompound visuals(RSNode node) {
        NBTTagCompound packet = new NBTTagCompound();
        packet.setString("Device", node.id);
        packet.setByte("Facing", (byte) node.facing);
        packet.setByte("Roll", (byte) node.roll);
        packet.setByte("Color", (byte) node.color);
        packet.setBoolean("Active", node.active);
        if (node.signal) packet.setBoolean("Signal", true);
        if (node.linkError) packet.setBoolean("LinkError", true);
        if (node.energy != 0) packet.setLong("Energy", node.energy);
        RSEnergy.writeClient(node, packet);
        if (node.is("disk_drive") || node.is("disk_interface") || RSContent.isPortable(node.id)) {
            int lights = 0;
            for (int i = 0; i < node.slots(); i++) {
                int status = RSStorage.state(node, i);
                if (RSStorage.isFluid(RSContent.id(node.getStackInSlot(i)))) status |= 8;
                lights |= status << (4 * i);
            }
            packet.setInteger("Lights", lights);
        }
        if (node.is("storage_monitor") && node.filters[0] != null) {
            packet.setLong("Displayed", node.displayAmount);
            NBTTagCompound icon = node.filters[0].write();
            // The vanilla S35 payload uses a signed short length. Never allow a giant item tag to corrupt a chunk.
            if (icon.hasKey("tag") && !fitsItemPacket(icon)) icon.removeTag("tag");
            packet.setTag("Icon", icon);
        }
        return packet;
    }

    static boolean fitsItemPacket(NBTTagCompound tag) {
        try {
            return CompressedStreamTools.compress(tag).length <= 24 * 1024;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    static void applyVisuals(RSNode node, NBTTagCompound packet) {
        if (packet == null || !node.is(packet.getString("Device"))) return;
        int facing = node.facing, roll = node.roll, color = node.color;
        boolean active = node.active;
        readOrientation(node, packet);
        node.active = packet.getBoolean("Active");
        node.signal = packet.getBoolean("Signal");
        node.linkError = packet.getBoolean("LinkError");
        node.energy = packet.getLong("Energy");
        RSEnergy.readClient(node, packet);
        node.diskStates = packet.getInteger("Lights");
        node.displayAmount = packet.getLong("Displayed");
        if (node.is("storage_monitor")) {
            node.filters[0] = RSKey.read(packet.getCompoundTag("Icon"));
            // The TESR draws the live resource and count independently of the chunk mesh.
            if (node.facing == facing && node.roll == roll && node.color == color && node.active == active) return;
        }
        if (node.getWorldObj() != null) {
            node.getWorldObj()
                .markBlockRangeForRenderUpdate(
                    node.xCoord - 1,
                    node.yCoord - 1,
                    node.zCoord - 1,
                    node.xCoord + 1,
                    node.yCoord + 1,
                    node.zCoord + 1);
        }
    }

    private static void readOrientation(RSNode node, NBTTagCompound tag) {
        int side = tag.getByte("Facing");
        node.facing = side >= 0 && side < 6 ? side : 2;
        node.roll = tag.getByte("Roll") & 3;
        node.color = tag.hasKey("Color") ? tag.getByte("Color") & 15 : RSContent.defaultColor(node.id);
    }
}
