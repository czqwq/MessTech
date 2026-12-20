package com.refinedmods.refinedstorage.legacy.integration.waila;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;
import static net.minecraft.util.StatCollector.translateToLocal;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.api.storage.StorageState;
import com.refinedmods.refinedstorage.legacy.RSBlock;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;
import com.refinedmods.refinedstorage.legacy.storage.RSStorage;
import com.refinedmods.refinedstorage.legacy.wireless.RSWireless;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.event.FMLInterModComms;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;
import mcp.mobius.waila.api.IWailaDataProvider;
import mcp.mobius.waila.api.IWailaRegistrar;
import mcp.mobius.waila.api.SpecialChars;

/** Present the drive and controller summaries through GTNH's optional Waila overlay. */
public final class RSWaila {

    private RSWaila() {}

    public static void register() {
        if (Loader.isModLoaded("Waila")) {
            FMLInterModComms.sendMessage("Waila", "register", Provider.class.getName() + ".register");
        }
    }

    public static final class Provider implements IWailaDataProvider {

        private static final String SUMMARY = "refinedstorage.summary";
        private static final String OPTION = "refinedstorage.waila.show";

        public static void register(IWailaRegistrar registrar) {
            Provider provider = new Provider();
            registrar.addConfig("Refined Storage", OPTION, OPTION, true);
            registrar.registerStackProvider(provider, RSBlock.class);
            registrar.registerBodyProvider(provider, RSNode.class);
            registrar.registerNBTProvider(provider, RSNode.class);
        }

        @Override
        public ItemStack getWailaStack(IWailaDataAccessor accessor, IWailaConfigHandler config) {
            if (!(accessor.getBlock() instanceof RSBlock block) || !RSContent.colorable(block.id)
                || !(accessor.getTileEntity() instanceof RSNode node)
                || !node.is(block.id)
                || node.color == RSContent.defaultColor(block.id)) return null;
            ItemStack stack = new ItemStack(block);
            NBTTagCompound color = new NBTTagCompound();
            color.setByte("Color", (byte) node.color);
            stack.setTagCompound(color);
            return stack;
        }

        @Override
        public NBTTagCompound getNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x,
            int y, int z) {
            if (!(tile instanceof RSNode node) || node.isInvalid()
                || node.getWorldObj() != world
                || player == null
                || player.worldObj != world
                || world.isRemote) return tag;
            // Waila traces from eye level to a face, not to the center of the block.
            double reach = player.theItemInWorldManager.getBlockReachDistance() + 1;
            if (node.getDistanceFrom(player.posX, player.posY + player.getEyeHeight(), player.posZ) > reach * reach)
                return tag;

            NBTTagCompound summary = new NBTTagCompound();
            tag.setTag(SUMMARY, summary);
            summary.setString("type", node.id);
            summary.setInteger("dimension", world.provider.dimensionId);
            if (!node.allows(player, Permission.OPEN)) {
                summary.setBoolean("denied", true);
                return tag;
            }

            boolean portable = RSContent.isPortable(node.id);
            boolean controller = RSContent.isController(node.id);
            if (!portable) {
                summary.setBoolean("active", node.online());
                if (controller && node.network != null)
                    summary.setInteger("controllers", node.network.controllerCount());
            }
            if ((controller || portable) && RSEnergy.required()) {
                summary.setLong("charge", RSEnergy.energy(node));
                summary.setLong("capacity", RSEnergy.capacity(node));
            }
            if (controller && node.network != null) {
                summary.setInteger(
                    "nodes",
                    node.network.nodes()
                        .size());
                if (RSEnergy.required()) summary.setLong("usage", node.network.usage());
            }
            if (node.is("wireless_transmitter")) summary.setInteger("range", RSWireless.range(node));
            if (node.is("network_transmitter") && node.linkError) summary.setBoolean("linkError", true);
            if (RSContent.isStorageBlock(node.id)) {
                if (unavailable(node, 0)) summary.setBoolean("unavailable", true);
                else addStorage(summary, node.id, RSStorage.stored(node));
            } else if (node.is("disk_drive") || node.is("disk_interface") || portable) {
                writeDisks(summary, node);
            }
            return tag;
        }

        private static boolean unavailable(RSNode node, int slot) {
            return node.online() && RSStorage.state(node, slot) == StorageState.INACTIVE.ordinal();
        }

        // Never send disk UUIDs, item or fluid keys, security cards, or the tile's persistent data.
        private static void writeDisks(NBTTagCompound summary, RSNode node) {
            NBTTagList disks = new NBTTagList();
            for (int i = 0; i < node.slots(); i++) {
                ItemStack stack = node.getStackInSlot(i);
                String id = RSContent.id(stack);
                if (!RSContent.isDisk(id)) continue;
                NBTTagCompound disk = new NBTTagCompound();
                disk.setInteger("slot", i + 1);
                disks.appendTag(disk);
                if (node.is("disk_drive") && unavailable(node, i)) {
                    // A second copy of this disk may already be mounted on a different network.
                    disk.setBoolean("unavailable", true);
                    summary.setBoolean("unavailable", true);
                    continue;
                }
                long stored = RSStorage.stored(stack);
                disk.setLong("used", stored);
                disk.setLong("max", RSStorage.capacity(id));
                disk.setBoolean("fluid", RSStorage.isFluid(id));
                addStorage(summary, id, stored);
            }
            summary.setTag("disks", disks);
            summary.setInteger("slots", node.slots());
        }

        private static void addStorage(NBTTagCompound summary, String id, long stored) {
            String type = RSStorage.isFluid(id) ? "fluids" : "items";
            summary.setLong(type, add(summary.getLong(type), stored));
            summary.setLong(type + "Max", add(summary.getLong(type + "Max"), RSStorage.capacity(id)));
        }

        private static long add(long a, long b) {
            return a > Long.MAX_VALUE - b ? Long.MAX_VALUE : a + b;
        }

        private static NBTTagCompound summary(IWailaDataAccessor accessor, IWailaConfigHandler config) {
            if (!config.getConfig(OPTION) || !(accessor.getBlock() instanceof RSBlock block)) return null;
            NBTTagCompound tag = accessor.getNBTData();
            if (tag == null || !tag.hasKey(SUMMARY, NBT.TAG_COMPOUND)) return null;
            NBTTagCompound summary = tag.getCompoundTag(SUMMARY);
            // Waila caches the last response by coordinates only.
            if (!block.id.equals(summary.getString("type"))
                || accessor.getWorld().provider.dimensionId != summary.getInteger("dimension")) return null;
            return summary;
        }

        @Override
        public List<String> getWailaBody(ItemStack stack, List<String> tip, IWailaDataAccessor accessor,
            IWailaConfigHandler config) {
            NBTTagCompound data = summary(accessor, config);
            if (data == null) return tip;
            if (data.getBoolean("denied")) {
                tip.add(translateToLocal("refinedstorage.waila.denied"));
                return tip;
            }
            if (data.getInteger("controllers") > 1) {
                tip.add(translateToLocal("refinedstorage.waila.controllers") + " " + data.getInteger("controllers"));
            }
            if (data.hasKey("active")) {
                tip.add(
                    translateToLocal(
                        data.getBoolean("active") ? "refinedstorage.waila.online" : "refinedstorage.waila.offline"));
            }
            if (data.getBoolean("linkError")) tip.add(translateToLocal("refinedstorage.waila.link_error"));
            if (data.hasKey("nodes")) tip
                .add(translateToLocalFormatted("refinedstorage.waila.nodes", formatNumber(data.getInteger("nodes"))));
            if (data.hasKey("usage"))
                tip.add(translateToLocalFormatted("refinedstorage.waila.usage", formatNumber(data.getLong("usage"))));
            // The Thermal Expansion provider adds its own RF display when an IEnergyReceiver is detected.
            if (data.getLong("capacity") == Long.MAX_VALUE)
                tip.add(translateToLocal("refinedstorage.energy.unlimited"));
            else if (data.hasKey("charge") && accessor.getNBTData()
                .getInteger("MaxStorage") <= 0) {
                    tip.add(
                        translateToLocalFormatted(
                            "refinedstorage.energy.stored",
                            formatNumber(data.getLong("charge")),
                            formatNumber(data.getLong("capacity"))));
                }
            if (data.hasKey("range")) {
                int range = data.getInteger("range");
                tip.add(
                    range == Integer.MAX_VALUE ? translateToLocal("refinedstorage.waila.unlimited_range")
                        : translateToLocalFormatted("refinedstorage.waila.range", formatNumber(range)));
            }
            if (data.hasKey("slots")) {
                int installed = data.getTagList("disks", NBT.TAG_COMPOUND)
                    .tagCount();
                tip.add(translateToLocalFormatted("refinedstorage.waila.disks", installed, data.getInteger("slots")));
            }
            if (data.getBoolean("unavailable")) tip.add(translateToLocal("refinedstorage.waila.unavailable"));
            if (data.hasKey("items")) appendStorage(tip, false, data.getLong("items"), data.getLong("itemsMax"));
            if (data.hasKey("fluids")) appendStorage(tip, true, data.getLong("fluids"), data.getLong("fluidsMax"));
            return tip;
        }

        private static void appendStorage(List<String> tip, boolean fluid, long used, long max) {
            String text = amount(fluid, used, max);
            if (max == Long.MAX_VALUE || max == 0) tip.add(text);
            else tip.add(
                SpecialChars.getRenderString(
                    "waila.bar",
                    text,
                    Integer.toString(fluid ? 0xFF2D91C1 : 0xFF3DABA3),
                    Integer.toString(fluid ? 0xFF2858A6 : 0xFF246366),
                    Double.toString((double) used / max)));
        }

        private static String amount(boolean fluid, long used, long max) {
            return translateToLocalFormatted(
                fluid ? "refinedstorage.waila.fluids" : "refinedstorage.waila.items",
                formatNumber(used),
                max == Long.MAX_VALUE ? "∞" : formatNumber(max));
        }

        @Override
        public boolean hasWailaAdvancedBody(ItemStack stack, IWailaDataAccessor accessor, IWailaConfigHandler config) {
            NBTTagCompound data = summary(accessor, config);
            return data != null && data.getInteger("slots") > 1
                && data.getTagList("disks", NBT.TAG_COMPOUND)
                    .tagCount() > 0;
        }

        @Override
        public List<String> getWailaAdvancedBody(ItemStack stack, List<String> tip, IWailaDataAccessor accessor,
            IWailaConfigHandler config) {
            NBTTagCompound data = summary(accessor, config);
            if (data == null) return tip;
            NBTTagList disks = data.getTagList("disks", NBT.TAG_COMPOUND);
            for (int i = 0; i < disks.tagCount(); i++) {
                NBTTagCompound disk = disks.getCompoundTagAt(i);
                String detail = disk.getBoolean("unavailable") ? translateToLocal("refinedstorage.waila.unavailable")
                    : amount(disk.getBoolean("fluid"), disk.getLong("used"), disk.getLong("max"));
                tip.add(translateToLocalFormatted("refinedstorage.waila.slot", disk.getInteger("slot"), detail));
            }
            return tip;
        }

        @Override
        public List<String> getWailaHead(ItemStack stack, List<String> tip, IWailaDataAccessor accessor,
            IWailaConfigHandler config) {
            return tip;
        }

        @Override
        public List<String> getWailaTail(ItemStack stack, List<String> tip, IWailaDataAccessor accessor,
            IWailaConfigHandler config) {
            return tip;
        }
    }
}
