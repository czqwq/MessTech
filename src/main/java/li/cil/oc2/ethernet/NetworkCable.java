/* SPDX-License-Identifier: MIT */

package li.cil.oc2.ethernet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.Content;
import li.cil.oc2.OC2;
import li.cil.oc2.block.DeviceTile;

/**
 * Two reciprocal records describe one physical cable. Only the end paid for in survival owns the
 * drop. An unloaded peer keeps its record and reconciles it when both chunks become available.
 */
final class NetworkCable {

    static final int MAX_CONNECTIONS = 2;
    private static final int MAX_DISTANCE = 16;
    private static final int RECHECK_TICKS = 20;
    private static final String LINKS = "oc2:links";
    private static final String START = "oc2:network_cable_link_start";

    private NetworkCable() {}

    static boolean isConnector(DeviceTile tile) {
        return tile != null && "network_connector".equals(tile.kind());
    }

    static void clearSelection(EntityPlayer player) {
        player.getEntityData()
            .removeTag(START);
    }

    static boolean activate(DeviceTile tile, EntityPlayer player) {
        if (!isConnector(tile)) return false;
        ItemStack held = player.getCurrentEquippedItem();
        String item = Content.id(held);
        boolean cut = player.isSneaking() && Content.isWrench(held);
        if (!cut && !"network_cable".equals(item)) return false;
        World world = tile.getWorldObj();
        if (world == null || world.isRemote || world != player.worldObj || held.stackSize < 1) return true;
        if (!tile.canUse(player) || !canEdit(player, tile, held)) {
            feedback(player, "error.denied");
            return true;
        }
        if (cut) {
            clearSelection(player);
            disconnect(tile);
            return true;
        }

        NBTTagCompound data = player.getEntityData();
        NBTTagCompound start = data.getCompoundTag(START);
        if (!data.hasKey(START, 10) || start.getInteger("dim") != world.provider.dimensionId || pointsAt(start, tile)) {
            clearSelection(player);
            if (links(tile).tagCount() >= MAX_CONNECTIONS) {
                feedback(player, "error.full");
            } else {
                NBTTagCompound selection = position(tile);
                selection.setInteger("dim", world.provider.dimensionId);
                selection.setString(
                    "id",
                    tile.deviceId()
                        .toString());
                selection.setString("owner", String.valueOf(tile.owner()));
                data.setTag(START, selection);
                feedback(player, "selected");
            }
            return true;
        }
        if (!inRange(tile, start)) {
            feedback(player, "error.too_far");
            return true;
        }
        if (!loaded(tile, start)) {
            feedback(player, "error.unloaded");
            return true;
        }
        DeviceTile first = tileAt(world, start);
        // The player has already clicked the first endpoint in reach. Recheck its identity, ownership
        // and world protection without requiring the player to be within reach of both ends at once.
        if (!isConnector(first) || !start.getString("id")
            .equals(
                first.deviceId()
                    .toString())
            || !start.getString("owner")
                .equals(String.valueOf(first.owner()))
            || !OC2.canAccess(first.owner(), player)
            || !canEdit(player, first, held)) {
            clearSelection(player);
            feedback(player, "error.changed");
            return true;
        }
        if (indexOf(first, tile, null) >= 0 || indexOf(tile, first, null) >= 0) {
            clearSelection(player);
            feedback(player, "error.exists");
            return true;
        }
        if (links(first).tagCount() >= MAX_CONNECTIONS || links(tile).tagCount() >= MAX_CONNECTIONS) {
            feedback(player, "error.full");
            return true;
        }
        if (!clear(first, tile)) {
            feedback(player, "error.obstructed");
            return true;
        }
        clearSelection(player);
        String id = UUID.randomUUID()
            .toString();
        boolean paid = !player.capabilities.isCreativeMode;
        append(first, tile, id, paid);
        append(tile, first, id, false);
        if (paid) {
            player.inventory.decrStackSize(player.inventory.currentItem, 1);
            player.inventory.markDirty();
        }
        first.sync();
        tile.sync();
        return true;
    }

    private static boolean canEdit(EntityPlayer player, DeviceTile tile, ItemStack held) {
        return player.worldObj.canMineBlock(player, tile.xCoord, tile.yCoord, tile.zCoord) && player.canPlayerEdit(
            tile.xCoord,
            tile.yCoord,
            tile.zCoord,
            tile.facing()
                .ordinal(),
            held);
    }

    private static void feedback(EntityPlayer player, String key) {
        player.addChatMessage(new ChatComponentTranslation("message.oc2.connector." + key));
    }

    static void tick(DeviceTile tile) {
        World world = tile.getWorldObj();
        if (world == null || world.isRemote || tile.isInvalid() || !isConnector(tile)) return;
        long offset = 31L * tile.xCoord + 13L * tile.yCoord + 7L * tile.zCoord;
        if ((world.getTotalWorldTime() + offset) % RECHECK_TICKS != 0) return;
        ForgeDirection back = tile.facing()
            .getOpposite();
        int x = tile.xCoord + back.offsetX;
        int y = tile.yCoord + back.offsetY;
        int z = tile.zCoord + back.offsetZ;
        if (world.blockExists(x, y, z) && world.isAirBlock(x, y, z)) {
            // The block's ordinary break hook removes its links once.
            world.func_147480_a(tile.xCoord, tile.yCoord, tile.zCoord, true);
            return;
        }
        boolean active = Ethernet.connected(tile);
        if (tile.active() != active) tile.setActive(active);

        if (!tile.data()
            .hasKey(LINKS, 9)) return;
        NBTTagList list = links(tile);
        for (int i = Math.min(MAX_CONNECTIONS, list.tagCount()) - 1; i >= 0; i--) {
            NBTTagCompound link = list.getCompoundTagAt(i);
            if (!inRange(tile, link) || link.getString("id")
                .length() != 36) {
                remove(tile, i, false);
                continue;
            }
            if (!loaded(tile, link)) continue;
            DeviceTile other = peer(tile, i);
            if (other == null || !clear(tile, other)) sever(tile, i, other);
        }
    }

    static void disconnect(DeviceTile tile) {
        World world = tile.getWorldObj();
        if (world == null || world.isRemote
            || world.restoringBlockSnapshots
            || !tile.data()
                .hasKey(LINKS))
            return;
        for (int i = Math.min(MAX_CONNECTIONS, links(tile).tagCount()) - 1; i >= 0; i--) {
            sever(tile, i, peer(tile, i));
        }
    }

    static List<ChunkCoordinates> connections(DeviceTile tile) {
        if (!tile.data()
            .hasKey(LINKS, 9)) return Collections.emptyList();
        NBTTagList list = links(tile);
        if (list.tagCount() == 0) return Collections.emptyList();
        List<ChunkCoordinates> result = new ArrayList<>(MAX_CONNECTIONS);
        for (int i = 0; i < Math.min(MAX_CONNECTIONS, list.tagCount()); i++) {
            NBTTagCompound link = list.getCompoundTagAt(i);
            if (inRange(tile, link)) {
                result.add(new ChunkCoordinates(link.getInteger("x"), link.getInteger("y"), link.getInteger("z")));
            }
        }
        return result;
    }

    /** A loaded replacement at the same coordinates cannot silently inherit a previous cable. */
    static DeviceTile peer(DeviceTile tile, int index) {
        if (index < 0 || !tile.data()
            .hasKey(LINKS, 9)) return null;
        NBTTagList list = links(tile);
        if (index >= list.tagCount()) return null;
        NBTTagCompound link = list.getCompoundTagAt(index);
        if (!inRange(tile, link) || !loaded(tile, link)) return null;
        DeviceTile other = tileAt(tile.getWorldObj(), link);
        String id = link.getString("id");
        return isConnector(other) && id.length() == 36 && indexOf(other, tile, id) >= 0 ? other : null;
    }

    private static void sever(DeviceTile tile, int index, DeviceTile other) {
        NBTTagCompound link = links(tile).getCompoundTagAt(index);
        if (other != null) {
            int reverse = indexOf(other, tile, link.getString("id"));
            if (reverse >= 0) remove(other, reverse, !link.getBoolean("paid"));
        }
        remove(tile, index, true);
    }

    private static void remove(DeviceTile tile, int index, boolean refund) {
        NBTTagList list = links(tile);
        NBTTagCompound old = (NBTTagCompound) list.removeTag(index);
        if (list.tagCount() == 0) tile.data()
            .removeTag(LINKS);
        if (!tile.isInvalid()) tile.sync();
        World world = tile.getWorldObj();
        if (!refund || !old.getBoolean("paid")
            || !world.getGameRules()
                .getGameRuleBooleanValue("doTileDrops")
            || world.restoringBlockSnapshots) return;
        EntityItem drop = new EntityItem(
            world,
            tile.xCoord + 0.5,
            tile.yCoord + 0.5,
            tile.zCoord + 0.5,
            Content.stack("network_cable"));
        drop.delayBeforeCanPickup = 10;
        world.spawnEntityInWorld(drop);
    }

    private static NBTTagList links(DeviceTile tile) {
        return tile.data()
            .getTagList(LINKS, 10);
    }

    private static void append(DeviceTile tile, DeviceTile peer, String id, boolean paid) {
        NBTTagList list = links(tile);
        NBTTagCompound link = position(peer);
        link.setString("id", id);
        link.setBoolean("paid", paid);
        list.appendTag(link);
        tile.data()
            .setTag(LINKS, list);
    }

    private static int indexOf(DeviceTile tile, DeviceTile peer, String id) {
        NBTTagList list = links(tile);
        for (int i = 0; i < Math.min(MAX_CONNECTIONS, list.tagCount()); i++) {
            NBTTagCompound link = list.getCompoundTagAt(i);
            if (pointsAt(link, peer) && (id == null || id.equals(link.getString("id")))) return i;
        }
        return -1;
    }

    private static NBTTagCompound position(DeviceTile tile) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("x", tile.xCoord);
        tag.setInteger("y", tile.yCoord);
        tag.setInteger("z", tile.zCoord);
        return tag;
    }

    private static boolean pointsAt(NBTTagCompound tag, DeviceTile tile) {
        return tag.getInteger("x") == tile.xCoord && tag.getInteger("y") == tile.yCoord
            && tag.getInteger("z") == tile.zCoord;
    }

    private static DeviceTile tileAt(World world, NBTTagCompound tag) {
        return Ethernet.tileAt(world, tag.getInteger("x"), tag.getInteger("y"), tag.getInteger("z"));
    }

    private static boolean inRange(DeviceTile tile, NBTTagCompound other) {
        double dx = (double) tile.xCoord - other.getInteger("x");
        double dy = (double) tile.yCoord - other.getInteger("y");
        double dz = (double) tile.zCoord - other.getInteger("z");
        double distance2 = dx * dx + dy * dy + dz * dz;
        return distance2 > 0 && distance2 < MAX_DISTANCE * MAX_DISTANCE;
    }

    private static boolean loaded(DeviceTile tile, NBTTagCompound other) {
        int x = other.getInteger("x");
        int y = other.getInteger("y");
        int z = other.getInteger("z");
        return tile.getWorldObj()
            .checkChunksExist(
                Math.min(tile.xCoord, x),
                Math.min(tile.yCoord, y),
                Math.min(tile.zCoord, z),
                Math.max(tile.xCoord, x),
                Math.max(tile.yCoord, y),
                Math.max(tile.zCoord, z));
    }

    private static boolean clear(DeviceTile a, DeviceTile b) {
        int dx = b.xCoord - a.xCoord;
        int dy = b.yCoord - a.yCoord;
        int dz = b.zCoord - a.zCoord;
        int extent = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
        if (extent <= 1) return true;
        // Skip the endpoint blocks themselves. Vanilla ray tracing mutates its start vector, and
        // grazing an edge can be asymmetric, so trace both ways with independent vectors.
        double step = 0.50001 / extent;
        World world = a.getWorldObj();
        return world.func_147447_a(point(a, b, step), point(b, a, step), false, true, false) == null
            && world.func_147447_a(point(b, a, step), point(a, b, step), false, true, false) == null;
    }

    private static Vec3 point(DeviceTile a, DeviceTile b, double step) {
        return Vec3.createVectorHelper(
            a.xCoord + 0.5 + (b.xCoord - a.xCoord) * step,
            a.yCoord + 0.5 + (b.yCoord - a.yCoord) * step,
            a.zCoord + 0.5 + (b.zCoord - a.zCoord) * step);
    }
}
