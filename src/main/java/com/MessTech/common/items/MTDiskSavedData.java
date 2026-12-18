package com.MessTech.common.items;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;

import com.MessTech.common.ae.AELargeCount;

import appeng.api.storage.data.IAEStack;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.relauncher.Side;

/** Keeps the existing world files and disk keys. Only changed disks need encoding at world save. */
abstract class MTDiskSavedData extends WorldSavedData {

    private static final String UUID_KEY = "messtechDiskUUID";
    private static final String DISKS = "disks";
    private static final String EXACT_COUNT = "messtechExactCount";
    private final Map<String, MTDiskContents<?>> opened = new HashMap<>();
    private final Set<String> changed = new HashSet<>();
    private NBTTagCompound disks = new NBTTagCompound();

    MTDiskSavedData(String name) {
        super(name);
    }

    static <D extends MTDiskSavedData> D get(String name, Class<D> type, Function<String, D> factory) {
        if (FMLCommonHandler.instance()
            .getEffectiveSide() != Side.SERVER) return null;
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return null;
        World world = server.worldServerForDimension(0);
        if (world == null || world.mapStorage == null) return null;
        D data = type.cast(world.mapStorage.loadData(type, name));
        if (data == null) {
            data = factory.apply(name);
            world.mapStorage.setData(name, data);
        }
        return data;
    }

    static String uuid(ItemStack disk) {
        return disk.hasTagCompound() ? disk.getTagCompound()
            .getString(UUID_KEY) : "";
    }

    static String ensureUuid(ItemStack disk) {
        String id = uuid(disk);
        if (id.isEmpty()) {
            id = UUID.randomUUID()
                .toString();
            disk.setTagInfo(UUID_KEY, new NBTTagString(id));
        }
        return id;
    }

    /** A key includes the channel for infinite disks. Mineral disks have their own item-only file. */
    @SuppressWarnings("unchecked")
    final <S extends IAEStack<S>> MTDiskContents<S> index(String key, Function<NBTTagCompound, S> decode) {
        return (MTDiskContents<S>) opened
            .computeIfAbsent(key, id -> new MTDiskContents<>(id, disks.getTagList(id, 10), decode, () -> {
                changed.add(id);
                markDirty();
            }));
    }

    static BigInteger readCount(NBTTagCompound tag) {
        return tag.hasKey(EXACT_COUNT) ? new BigInteger(tag.getString(EXACT_COUNT))
            : BigInteger.valueOf(tag.getLong("Cnt"));
    }

    static void writeCount(NBTTagCompound tag, BigInteger amount) {
        tag.setLong("Cnt", AELargeCount.project(amount));
        if (amount.compareTo(AELargeCount.LONG_MAX) > 0) tag.setString(EXACT_COUNT, amount.toString());
        else tag.removeTag(EXACT_COUNT);
    }

    @Override
    public final void readFromNBT(NBTTagCompound nbt) {
        opened.clear();
        changed.clear();
        disks = nbt.getCompoundTag(DISKS);
    }

    @Override
    public final void writeToNBT(NBTTagCompound nbt) {
        for (String id : changed) {
            NBTTagList list = opened.get(id)
                .encode();
            if (list.tagCount() == 0) disks.removeTag(id);
            else disks.setTag(id, list);
        }
        changed.clear();
        nbt.setTag(DISKS, disks);
    }
}
