package com.appliedbotania.pool;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChunkCoordinates;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.WorldEvent;

import com.appliedbotania.BotaniaApplie;

import appeng.api.parts.IPartHost;
import appeng.helpers.IInterfaceHost;
import appeng.parts.AEBasePart;
import appeng.tile.AEBaseTile;
import appeng.util.Platform;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import vazkii.botania.api.BotaniaAPI;
import vazkii.botania.api.mana.ManaNetworkEvent;
import vazkii.botania.api.subtile.ISubTileContainer;
import vazkii.botania.api.subtile.SubTileFunctional;
import vazkii.botania.api.subtile.SubTileGenerating;
import vazkii.botania.common.item.ModItems;

public final class InterfacePools {

    private static final Set<IInterfaceHost> pending = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<TileEntity> registered = Collections.newSetFromMap(new WeakHashMap<>());

    public static boolean hasCard(IInventory inventory) {
        if (inventory == null) return false;
        for (int i = 0; i < inventory.getSizeInventory(); i++) {
            ItemStack stack = inventory.getStackInSlot(i);
            if (stack != null && stack.getItem() == BotaniaApplie.poolCard) return true;
        }
        return false;
    }

    public interface Target {

        boolean appliedbotania$hasCard();

        void appliedbotania$setCard(boolean installed);
    }

    // Only the two AE tile classes need a card. Leave native pools and collectors alone.
    public static boolean rejected(Object candidate) {
        if (!(candidate instanceof Target target)) return false;
        TileEntity tile = (TileEntity) candidate;
        if (tile.isInvalid() || tile.getWorldObj() == null) return true;
        return tile.getWorldObj().isRemote ? !target.appliedbotania$hasCard() : find(tile) == null;
    }

    public static TileEntity replacement(TileEntity flower, TileEntity old, boolean collector) {
        if (!rejected(old) || flower.getWorldObj().isRemote) return old;
        // Drop a stale registration before looking for another pool, even before the next server tick.
        if (old.getWorldObj() != null) {
            ManaNetworkEvent.removeCollector(old);
            ManaNetworkEvent.removePool(old);
        }
        var network = BotaniaAPI.internalHandler.getManaNetworkInstance();
        var pos = new ChunkCoordinates(flower.xCoord, flower.yCoord, flower.zCoord);
        TileEntity next = collector ? network.getClosestCollector(pos, flower.getWorldObj(), SubTileGenerating.RANGE)
            : network.getClosestPool(pos, flower.getWorldObj(), SubTileFunctional.RANGE);
        flower.markDirty();
        flower.getWorldObj()
            .markBlockForUpdate(flower.xCoord, flower.yCoord, flower.zCoord);
        return rejected(next) ? null : next;
    }

    private static boolean equipped(IInterfaceHost host) {
        return host.getInterfaceDuality() != null && hasCard(
            host.getInterfaceDuality()
                .getUpgrades());
    }

    public static IInterfaceHost find(TileEntity tile) {
        if (tile == null || tile.isInvalid()) return null;
        if (tile instanceof IInterfaceHost host && equipped(host)) return host;
        if (tile instanceof IPartHost parts) {
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                if (parts.getPart(side) instanceof appeng.parts.misc.PartInterface part && equipped(part)) return part;
                if (parts.getPart(side) instanceof appeng.parts.p2p.PartP2PInterface part && equipped(part))
                    return part;
            }
        }
        return null;
    }

    public static void track(IInterfaceHost host) {
        if (Platform.isServer()) pending.add(host);
    }

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        // Parts may not have their host yet when their inventory NBT is read.
        for (IInterfaceHost host : pending.toArray(new IInterfaceHost[0])) {
            if (host == null) continue;
            if (host instanceof AEBasePart part && part.getHost() == null) continue;
            TileEntity tile = host.getTileEntity();
            if (tile == null || tile.getWorldObj() == null) continue;
            pending.remove(host);
            if (tile instanceof Target && find(tile) != null && registered.add(tile)) {
                ((AEBaseTile) tile).markForUpdate();
                ManaNetworkEvent.addCollector(tile);
                ManaNetworkEvent.addPool(tile);
            }
        }
        registered.removeIf(tile -> {
            if (find(tile) != null && tile.getWorldObj()
                .blockExists(tile.xCoord, tile.yCoord, tile.zCoord)
                && tile.getWorldObj()
                    .getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile)
                return false;
            if (!tile.isInvalid() && tile.getWorldObj()
                .blockExists(tile.xCoord, tile.yCoord, tile.zCoord)) ((AEBaseTile) tile).markForUpdate();
            ManaNetworkEvent.removeCollector(tile);
            ManaNetworkEvent.removePool(tile);
            return true;
        });
    }

    @SubscribeEvent
    public void unload(WorldEvent.Unload event) {
        if (event.world.isRemote) return;
        registered.removeIf(tile -> tile.getWorldObj() == event.world);
        pending.removeIf(
            host -> !(host instanceof AEBasePart part && part.getHost() == null) && host.getTileEntity() != null
                && host.getTileEntity()
                    .getWorldObj() == event.world);
    }

    @SubscribeEvent
    public void bindFlowers(PlayerInteractEvent event) {
        if (event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK || event.world.isRemote) return;
        ItemStack held = event.entityPlayer.getHeldItem();
        if (held == null || held.getItem() != ModItems.obedienceStick) return;
        TileEntity tile = event.world.getTileEntity(event.x, event.y, event.z);
        if (!(tile instanceof TileFluixManaPool) && find(tile) == null) return;
        int r = SubTileGenerating.RANGE;
        for (int x = -r; x <= r; x++) for (int y = -r; y <= r; y++) for (int z = -r; z <= r; z++) {
            if (x * x + y * y + z * z > r * r || !event.world.blockExists(event.x + x, event.y + y, event.z + z))
                continue;
            if (event.world.getTileEntity(event.x + x, event.y + y, event.z + z) instanceof ISubTileContainer container
                && container.getSubTile() instanceof SubTileGenerating flower) flower.linkToForcefully(tile);
        }
    }
}
