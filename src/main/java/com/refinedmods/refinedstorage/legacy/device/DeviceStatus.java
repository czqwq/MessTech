package com.refinedmods.refinedstorage.legacy.device;

import java.util.Map;
import java.util.TreeMap;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.automation.RSAutomation;
import com.refinedmods.refinedstorage.legacy.automation.RSInterfaceNode;
import com.refinedmods.refinedstorage.legacy.craft.RSCrafting;
import com.refinedmods.refinedstorage.legacy.external.RSExternal;
import com.refinedmods.refinedstorage.legacy.network.RSNetwork;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;
import com.refinedmods.refinedstorage.legacy.storage.RSStorage;
import com.refinedmods.refinedstorage.legacy.wireless.RSWireless;
import com.refinedmods.refinedstorage.legacy.world.RSWorld;

/** Separate live telemetry from the editable configuration. Send counts, never a copy of the network contents. */
final class DeviceStatus {

    private NBTTagList devices;

    NBTTagCompound snapshot(RSNode node, int ticks) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setBoolean("online", node.online());
        tag.setBoolean("enabled", node.enabled());
        tag.setLong("cost", RSEnergy.usage(node));
        if (RSContent.isController(node.id)) {
            controller(tag, node, ticks);
        } else if (RSContent.isStorageBlock(node.id)) {
            addStorage(tag, node.id, RSStorage.stored(node));
            tag.setBoolean("inactive", node.active && RSStorage.state(node, 0) == 1);
        } else {
            switch (node.id) {
                case "disk_drive", "disk_interface" -> {
                    for (int i = 0; i < node.slots(); i++) {
                        ItemStack disk = node.getStackInSlot(i);
                        if (disk == null) continue;
                        addStorage(tag, RSContent.id(disk), RSStorage.stored(disk));
                        if (node.active && RSStorage.state(node, i) == 1) {
                            tag.setInteger("inactiveMask", tag.getInteger("inactiveMask") | (1 << i));
                        }
                    }
                }
                case "exporter", "interface", "constructor" -> {
                    if (node instanceof RSInterfaceNode iface) tanks(tag, iface);
                    if (node.online()) {
                        for (int i = 0; i < node.filterSlots(); i++) {
                            int state = node.is("constructor") ? RSWorld.constructorState(node, i)
                                : RSAutomation.status(node, i);
                            if (state > 0) tag.setByte("result" + i, (byte) state);
                        }
                    }
                }
                case "external_storage" -> {
                    tag.setLong("items", RSExternal.stored(node, false));
                    tag.setLong("fluids", RSExternal.stored(node, true));
                }
                case "wireless_transmitter" -> tag.setInteger("range", RSWireless.range(node));
                case "network_transmitter" -> link(tag, node);
                case "detector", "storage_monitor" -> {
                    tag.setLong("display", node.displayAmount);
                    tag.setBoolean("signal", node.signal);
                }
                case "relay" -> tag.setBoolean("energyRequired", RSEnergy.required());
                case "autocrafter" -> {
                    tag.setBoolean("head", RSCrafting.head(node) == node);
                    tag.setBoolean("busy", RSCrafting.busy(node));
                    tag.setBoolean("locked", RSCrafting.locked(node));
                }
                default -> {}
            }
        }
        return tag;
    }

    private void controller(NBTTagCompound tag, RSNode node, int ticks) {
        RSNetwork network = node.network;
        tag.setLong("energy", RSEnergy.energy(node));
        tag.setLong("capacity", RSEnergy.capacity(node));
        if (network == null) {
            devices = null;
            return;
        }
        tag.setLong("usage", network.usage());
        tag.setLong("pooled", network.energy());
        tag.setLong("pooledCapacity", network.capacity());
        tag.setInteger(
            "nodes",
            network.nodes()
                .size());
        if (devices == null || ticks % 20 == 0) {
            Map<String, NBTTagCompound> groups = new TreeMap<>();
            for (RSNode other : network.nodes()) {
                NBTTagCompound entry = groups.computeIfAbsent(other.id, id -> {
                    NBTTagCompound group = new NBTTagCompound();
                    group.setString("id", id);
                    return group;
                });
                entry.setInteger("count", entry.getInteger("count") + 1);
                entry.setLong("cost", add(entry.getLong("cost"), RSEnergy.usage(other)));
            }
            devices = new NBTTagList();
            groups.values()
                .forEach(devices::appendTag);
        }
        tag.setTag("devices", devices);
    }

    private static void addStorage(NBTTagCompound tag, String id, long amount) {
        String type = RSStorage.isFluid(id) ? "fluids" : "items";
        long capacity = RSStorage.capacity(id);
        tag.setLong(type, add(tag.getLong(type), amount));
        tag.setLong(type + "Max", add(tag.getLong(type + "Max"), capacity));
    }

    private static long add(long a, long b) {
        return b > Long.MAX_VALUE - a ? Long.MAX_VALUE : a + b;
    }

    private static void tanks(NBTTagCompound tag, RSInterfaceNode iface) {
        for (int i = 0; i < iface.slots(); i++) {
            FluidStack fluid = iface.contents(i);
            RSKey key = RSKey.of(fluid);
            if (key == null) continue;
            NBTTagCompound data = key.write();
            data.setInteger("amount", fluid.amount);
            tag.setTag("tank" + i, data);
        }
    }

    private static void link(NBTTagCompound tag, RSNode node) {
        if (node.getStackInSlot(0) == null) return;
        tag.setBoolean("card", true);
        RSNode receiver = RSWireless.receiver(node);
        if (receiver == null || node.linkError) return;
        tag.setBoolean("linked", true);
        tag.setInteger("dimension", receiver.getWorldObj().provider.dimensionId);
        if (node.getWorldObj() == receiver.getWorldObj()) {
            double x = (double) receiver.xCoord - node.xCoord;
            double y = (double) receiver.yCoord - node.yCoord;
            double z = (double) receiver.zCoord - node.zCoord;
            tag.setLong("distance", Math.round(Math.sqrt(x * x + y * y + z * z)));
        }
    }
}
