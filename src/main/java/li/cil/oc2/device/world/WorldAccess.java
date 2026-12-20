/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.world;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.block.Block;
import net.minecraft.block.BlockChest;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.player.EntityInteractEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fluids.IFluidHandler;

import com.mojang.authlib.GameProfile;

import cpw.mods.fml.common.eventhandler.Event;
import li.cil.oc2.Config;
import li.cil.oc2.MachineHost;
import li.cil.oc2.block.DeviceTile;

/** Geometry and Forge protection checks for a single face. Never retain a live external handler across requests. */
final class WorldAccess {

    // FakePlayerFactory caches by profile alone in 1.7.10. A player from another dimension is not a valid actor.
    private static final Map<WorldServer, WeakReference<FakePlayer>> PLAYERS = new WeakHashMap<>();
    private static final int MAX_HANDLERS = 32;

    final MachineHost host;
    final World world;
    final int x;
    final int y;
    final int z;
    final ForgeDirection side;

    WorldAccess(MachineHost host, int x, int y, int z, ForgeDirection side) {
        this.host = host;
        this.world = host.world();
        this.x = x;
        this.y = y;
        this.z = z;
        this.side = side;
    }

    static WorldAccess neighbor(MachineHost host, int x, int y, int z, ForgeDirection dir) {
        if (dir == null || dir == ForgeDirection.UNKNOWN) throw new IllegalArgumentException("invalid side");
        return new WorldAccess(host, x + dir.offsetX, y + dir.offsetY, z + dir.offsetZ, dir.getOpposite());
    }

    boolean loaded() {
        return world instanceof WorldServer && !world.isRemote && host.world() == world && world.blockExists(x, y, z);
    }

    Block block() {
        if (!loaded()) throw new IllegalStateException("target unloaded");
        return world.getBlock(x, y, z);
    }

    TileEntity tile() {
        if (!loaded()) return null;
        TileEntity tile = world.getTileEntity(x, y, z);
        return tile != null && !tile.isInvalid() ? tile : null;
    }

    private static final class Actor extends FakePlayer {

        Actor(WorldServer world) {
            super(world, new GameProfile(Config.fakePlayerUUID, "[oc2]"));
            // Some protection handlers send a correction packet even to a Forge fake player.
            playerNetServerHandler = new NetHandlerPlayServer(mcServer, new NetworkManager(false), this) {

                @Override
                public void sendPacket(Packet packet) {}
            };
            theItemInWorldManager.setGameType(WorldSettings.GameType.SURVIVAL);
        }

        @Override
        public ChunkCoordinates getPlayerCoordinates() {
            return new ChunkCoordinates((int) Math.floor(posX), (int) Math.floor(posY), (int) Math.floor(posZ));
        }
    }

    FakePlayer player() {
        WorldServer level = (WorldServer) world;
        WeakReference<FakePlayer> ref = PLAYERS.get(level);
        FakePlayer actor = ref == null ? null : ref.get();
        if (actor == null) {
            actor = new Actor(level);
            PLAYERS.put(level, new WeakReference<>(actor));
        }
        actor.setPosition(x + side.offsetX + 0.5, y + side.offsetY, z + side.offsetZ + 0.5);
        return actor;
    }

    boolean allowed() {
        if (!loaded() || side == null || side == ForgeDirection.UNKNOWN) return false;
        Block original = block();
        TileEntity originalTile = tile();
        if (!ownerAllows(originalTile)) return false;
        FakePlayer actor = player();
        if (!world.canMineBlock(actor, x, y, z) || !actor.canPlayerEdit(x, y, z, side.ordinal(), null)) return false;
        PlayerInteractEvent event = ForgeEventFactory
            .onPlayerInteract(actor, PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK, x, y, z, side.ordinal(), world);
        return !event.isCanceled() && event.useBlock != Event.Result.DENY
            && event.useItem != Event.Result.DENY
            && loaded()
            && block() == original
            && tile() == originalTile
            && ownerAllows(originalTile);
    }

    private boolean ownerAllows(TileEntity target) {
        return !Config.ownerOnly || !(target instanceof DeviceTile device)
            || device.owner() == null
            || device.owner()
                .equals(host.owner());
    }

    void requireAccess() {
        if (!allowed()) throw new IllegalArgumentException("target is unloaded or protected");
    }

    boolean canNotifyNeighbors() {
        // TileEntity.markDirty() and comparator updates can walk two blocks horizontally.
        return loaded() && world.checkChunksExist(x - 2, y, z - 2, x + 2, y, z + 2);
    }

    AxisAlignedBB bounds() {
        return AxisAlignedBB.getBoundingBox(x, y, z, x + 1, y + 1, z + 1);
    }

    private List<Entity> entities() {
        if (!loaded()) throw new IllegalStateException("target unloaded");
        return world.getEntitiesWithinAABBExcludingEntity(host instanceof Entity entity ? entity : null, bounds());
    }

    private boolean mayUse(Entity entity) {
        if (entity.isDead || entity instanceof EntityPlayer || entity instanceof MachineHost) return false;
        if (MinecraftForge.EVENT_BUS.post(new EntityInteractEvent(player(), entity))) {
            throw new IllegalArgumentException("entity protected");
        }
        return present(entity);
    }

    private boolean present(Entity entity) {
        return loaded() && !entity.isDead && entity.worldObj == world && entity.boundingBox.intersectsWith(bounds());
    }

    int slots() {
        List<Items.Port> ports = items(false);
        return ports.isEmpty() ? 0
            : ports.get(0)
                .size();
    }

    int physicalSlots() {
        List<Items.Port> ports = items(false);
        return ports.isEmpty() ? 0 : ((Items.Inventory) ports.get(0)).physicalSize();
    }

    Items.Inventory inventory() {
        List<Items.Port> ports = items(false);
        if (ports.isEmpty()) throw new IllegalArgumentException("no inventory");
        return (Items.Inventory) ports.get(0);
    }

    String inventoryName() {
        Object source = inventory().identity();
        return source instanceof Entity entity ? EntityList.getEntityString(entity) : block().getUnlocalizedName();
    }

    private IInventory chest(BlockChest chest) {
        // Vanilla's double-chest helper looks up all four adjacent blocks unconditionally.
        for (ForgeDirection facing : ForgeDirection.VALID_DIRECTIONS) {
            if (facing.offsetY != 0) continue;
            int adjacentX = x + facing.offsetX;
            int adjacentZ = z + facing.offsetZ;
            if (!world.blockExists(adjacentX, y, adjacentZ)) throw new IllegalArgumentException("chest edge unloaded");
            if (world.getBlock(adjacentX, y, adjacentZ) == chest) {
                WorldAccess half = new WorldAccess(host, adjacentX, y, adjacentZ, side);
                half.requireAccess();
                if (!(half.tile() instanceof TileEntityChest)) throw new IllegalArgumentException("missing chest half");
            }
        }
        if (!(tile() instanceof TileEntityChest) || block() != chest) throw new IllegalStateException("chest removed");
        return chest.func_149951_m(world, x, y, z);
    }

    private boolean usable(IInventory inventory) {
        // OC2 drive access is governed by the controller's owner, not the fake player's UUID.
        if (inventory instanceof DeviceTile device) return ownerAllows(device);
        return inventory.isUseableByPlayer(player());
    }

    private Items.Inventory itemPort(IInventory inventory, TileEntity target) {
        if (!usable(inventory)) throw new IllegalArgumentException("inventory protected");
        if (inventory instanceof Entity entity) {
            return new Items.Inventory(inventory, side, () -> present(entity) && usable(inventory));
        }
        return new Items.Inventory(inventory, side, () -> {
            if (tile() != target || !canNotifyNeighbors()) return false;
            // Both halves of a double chest can notify comparators.
            if (target instanceof TileEntityChest && !world.checkChunksExist(x - 3, y, z - 3, x + 3, y, z + 3)) {
                return false;
            }
            return usable(inventory);
        });
    }

    List<Items.Port> items(boolean allowWorld) {
        requireAccess();
        List<Items.Port> ports = new ArrayList<>();
        TileEntity target = tile();
        if (target instanceof IInventory inventory) {
            if (inventory instanceof TileEntityChest && block() instanceof BlockChest chest) {
                inventory = chest(chest);
                if (inventory == null) throw new IllegalArgumentException("chest obstructed");
            }
            ports.add(itemPort(inventory, target));
        }
        for (Entity entity : entities()) {
            if (entity instanceof IInventory inventory && mayUse(entity)) {
                ports.add(itemPort(inventory, null));
                if (ports.size() >= MAX_HANDLERS) break;
            }
        }
        if (tile() != target) throw new IllegalStateException("inventory removed");
        if (ports.isEmpty() && allowWorld && block().getCollisionBoundingBoxFromPool(world, x, y, z) == null) {
            ports.add(new Items.Ground(this));
        }
        return ports;
    }

    int tanks() {
        List<Fluids.Port> ports = fluids(false);
        return ports.isEmpty() ? 0
            : ports.get(0)
                .size();
    }

    Fluids.Port tank() {
        List<Fluids.Port> ports = fluids(false);
        if (ports.isEmpty()) throw new IllegalArgumentException("no fluid container");
        return ports.get(0);
    }

    List<Fluids.Port> fluids(boolean allowWorld) {
        requireAccess();
        List<Fluids.Port> ports = new ArrayList<>();
        TileEntity target = tile();
        if (target instanceof IFluidHandler handler) {
            if (target instanceof IInventory inventory && !usable(inventory)) {
                throw new IllegalArgumentException("tank protected");
            }
            ports.add(
                new Fluids.Handler(
                    handler,
                    side,
                    () -> tile() == target && canNotifyNeighbors()
                        && (!(target instanceof IInventory inventory) || usable(inventory))));
        } else if (block() == Blocks.cauldron) ports.add(new Fluids.Cauldron(this));
        for (Entity entity : entities()) {
            if (entity instanceof IFluidHandler handler && mayUse(entity)) {
                if (entity instanceof IInventory inventory && !usable(inventory)) {
                    throw new IllegalArgumentException("tank protected");
                }
                ports.add(
                    new Fluids.Handler(
                        handler,
                        side,
                        () -> present(entity) && (!(entity instanceof IInventory inventory) || usable(inventory))));
                if (ports.size() >= MAX_HANDLERS) break;
            }
        }
        if (tile() != target) throw new IllegalStateException("tank removed");
        if (ports.isEmpty() && allowWorld && Fluids.OpenWorld.supported(this)) ports.add(new Fluids.OpenWorld(this));
        return ports;
    }
}
