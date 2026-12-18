package com.appliedbotania.integration;

import java.text.NumberFormat;
import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.appliedbotania.pool.BlockFluixManaPool;
import com.appliedbotania.pool.TileFluixManaPool;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.event.FMLInterModComms;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;
import mcp.mobius.waila.api.IWailaDataProvider;
import mcp.mobius.waila.api.IWailaRegistrar;
import mcp.mobius.waila.api.SpecialChars;

/** Waila replacement for the upstream TOP mana-pool probe. */
public final class WailaIntegration {

    private WailaIntegration() {}

    public static void register() {
        if (Loader.isModLoaded("Waila")) {
            FMLInterModComms.sendMessage("Waila", "register", WailaProvider.class.getName() + ".callbackRegister");
        }
    }

    public static final class WailaProvider implements IWailaDataProvider {

        public static void callbackRegister(IWailaRegistrar registrar) {
            WailaProvider provider = new WailaProvider();
            registrar.registerBodyProvider(provider, BlockFluixManaPool.class);
            registrar.registerNBTProvider(provider, BlockFluixManaPool.class);
        }

        @Override
        public ItemStack getWailaStack(IWailaDataAccessor accessor, IWailaConfigHandler config) {
            return null;
        }

        @Override
        public List<String> getWailaHead(ItemStack stack, List<String> tip, IWailaDataAccessor accessor,
            IWailaConfigHandler config) {
            return tip;
        }

        @Override
        public List<String> getWailaBody(ItemStack stack, List<String> tip, IWailaDataAccessor accessor,
            IWailaConfigHandler config) {
            NBTTagCompound data = accessor.getNBTData();
            if (data.hasKey("appliedbotaniaMana")) {
                long capacity = data.getLong("appliedbotaniaCapacity");
                double fill = capacity <= 0 ? 0 : (double) data.getLong("appliedbotaniaMana") / capacity;
                String status = data.getBoolean("appliedbotaniaOnline") ? "online" : "offline";
                tip.add(
                    SpecialChars.getRenderString(
                        "waila.bar",
                        StatCollector.translateToLocal("appliedbotania.status." + status),
                        Integer.toString(0xFF4CCFFF),
                        Integer.toString(0xFF1455AE),
                        Double.toString(fill)));
                tip.add(
                    StatCollector.translateToLocalFormatted(
                        "appliedbotania.waila.mana",
                        NumberFormat.getIntegerInstance()
                            .format(data.getLong("appliedbotaniaMana")),
                        NumberFormat.getIntegerInstance()
                            .format(data.getLong("appliedbotaniaCapacity"))));
            }
            return tip;
        }

        @Override
        public List<String> getWailaTail(ItemStack stack, List<String> tip, IWailaDataAccessor accessor,
            IWailaConfigHandler config) {
            return tip;
        }

        @Override
        public NBTTagCompound getNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x,
            int y, int z) {
            if (tile instanceof TileFluixManaPool) {
                TileFluixManaPool pool = (TileFluixManaPool) tile;
                tag.setBoolean("appliedbotaniaOnline", pool.online());
                tag.setLong("appliedbotaniaMana", pool.displayed());
                tag.setLong("appliedbotaniaCapacity", pool.capacity());
            }
            return tag;
        }
    }
}
