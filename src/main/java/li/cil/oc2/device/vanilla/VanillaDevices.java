/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.vanilla;

import java.util.List;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.block.BlockJukebox.TileEntityJukebox;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityBeacon;
import net.minecraft.tileentity.TileEntityBrewingStand;
import net.minecraft.tileentity.TileEntityComparator;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.tileentity.TileEntityMobSpawner;
import net.minecraft.tileentity.TileEntityNote;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import li.cil.oc2.MachineHost;
import li.cil.oc2.OC2;
import li.cil.oc2.rpc.RpcDevice;

/** OC2's vanilla block providers. Inventory slots are a separate device on the same bus address. */
public final class VanillaDevices {

    private static boolean etFuturum;

    private VanillaDevices() {}

    public static void initialize() {
        etFuturum = Loader.isModLoaded("etfuturum");
        MinecraftForge.EVENT_BUS.register(new NoteBlockDevice.Events());
        JukeboxDevice.Events jukebox = new JukeboxDevice.Events();
        MinecraftForge.EVENT_BUS.register(jukebox);
        FMLCommonHandler.instance()
            .bus()
            .register(jukebox);
    }

    public static void addDevices(MachineHost host, int x, int y, int z, ForgeDirection side, UUID id, String[] aliases,
        List<RpcDevice> out) {
        World world = host.world();
        if (!(world instanceof WorldServer) || !world.blockExists(x, y, z)) return;
        Block block = world.getBlock(x, y, z);
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile != null && tile.isInvalid()) return;
        if (etFuturum) {
            try {
                if (EtFuturumDevices.attach(host, x, y, z, side, block, tile, id, aliases, out)) return;
            } catch (LinkageError incompatible) {
                etFuturum = false;
                OC2.LOG.warn("Et Futurum peripheral support unavailable for this version", incompatible);
            }
        }
        if (tile == null) return;
        if ((block == Blocks.furnace || block == Blocks.lit_furnace) && tile instanceof TileEntityFurnace furnace) {
            out.add(new RpcDevice(id, "furnace", FurnaceDevice.vanilla(host, furnace, side), aliases));
        } else if (block == Blocks.brewing_stand && tile instanceof TileEntityBrewingStand stand) {
            out.add(new RpcDevice(id, "brewing_stand", new BrewingStandDevice(host, stand, side, () -> 0), aliases));
        } else if (block == Blocks.beacon && tile instanceof TileEntityBeacon beacon) {
            out.add(new RpcDevice(id, "beacon", new BeaconDevice(host, beacon, side), aliases));
        } else if (block == Blocks.mob_spawner && tile instanceof TileEntityMobSpawner spawner) {
            out.add(new RpcDevice(id, "spawner", new SpawnerDevice(host, spawner, side), aliases));
        } else if ((block == Blocks.powered_comparator || block == Blocks.unpowered_comparator)
            && tile instanceof TileEntityComparator comparator) {
                out.add(new RpcDevice(id, "comparator", new ComparatorDevice(host, comparator, side), aliases));
            } else
            if ((block == Blocks.standing_sign || block == Blocks.wall_sign) && tile instanceof TileEntitySign sign) {
                out.add(new RpcDevice(id, "sign", new SignDevice(host, sign, side), aliases));
            } else if (block == Blocks.noteblock && tile instanceof TileEntityNote note) {
                out.add(new RpcDevice(id, "note_block", new NoteBlockDevice(host, note, side), aliases));
            } else if (block == Blocks.jukebox && tile instanceof TileEntityJukebox jukebox) {
                out.add(new RpcDevice(id, "jukebox", new JukeboxDevice(host, jukebox, side), aliases));
            }
    }
}
