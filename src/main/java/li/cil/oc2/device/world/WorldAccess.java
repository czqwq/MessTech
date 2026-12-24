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
import net.minecraftforge.fluids.FluidTank;
import net.minecraftforge.fluids.IFluidHandler;
import net.minecraftforge.fluids.IFluidTank;

import com.mojang.authlib.GameProfile;

import cpw.mods.fml.common.eventhandler.Event;
import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.block.ComputerTile;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.robot.RobotEntity;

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
    private final RobotPort controller;

    WorldAccess(MachineHost host, int x, int y, int z, ForgeDirection side) {
        this.host = host;
        this.world = host.world();
        this.x = x;
        this.y = y;
        this.z = z;
        this.side = side;
        this.controller = host instanceof RobotEntity robot ? new RobotPort(robot) : null;
    }

    static WorldAccess neighbor(MachineHost host, int x, int y, int z, ForgeDirection dir) {
        if (dir == null || dir == ForgeDirection.UNKNOWN) throw new IllegalArgumentException("invalid side");
        return new WorldAccess(host, x + dir.offsetX, y + dir.offsetY, z + dir.offsetZ, dir.getOpposite());
    }

    boolean loaded() {
        return world instanceof WorldServer && !world.isRemote
            && host.world() == world
            && world.blockExists(x, y, z)
            && (controller == null || controller.current());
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
        if (target instanceof ComputerTile computer) return machineAllowed(computer);
        return !Config.ownerOnly || !(target instanceof DeviceTile device)
            || device.owner() == null
            || device.owner()
                .equals(host.owner());
    }

    private boolean machineAllowed(MachineHost target) {
        // A Forge fake player's UUID is used only for the region's protection event, never as the owner's identity.
        return target != host && WorldDevices.ownersMatch(Config.ownerOnly, host.owner(), target.owner());
    }

    private boolean computerPresent(ComputerTile computer) {
        return machineAllowed(computer) && computer.world() == world
            && computer.x() == x
            && computer.y() == y
            && computer.z() == z
            && tile() == computer
            && block() == Content.block("computer");
    }

    boolean computerFront(ComputerTile computer) {
        return computerPresent(computer) && side == computer.facing();
    }

    private Items.Inventory computerPort(ComputerTile computer) {
        if (!computerPresent(computer)) throw new IllegalArgumentException("computer unavailable");
        IInventory hardware = computer.hardware();
        return Items.machine(
            hardware,
            computer,
            () -> computerPresent(computer) && computer.hardware() == hardware,
            () -> computerPresent(computer) && computer.hardware() == hardware
                && canNotifyNeighbors()
                && !computer.active()
                && computer.state()
                    .hardwareIdle(),
            computer::saveInstalledDevices);
    }

    void requireAccess() {
        if (!allowed()) throw new IllegalArgumentException("target is unloaded or protected");
    }

    boolean canNotifyNeighbors() {
        // TileEntity.markDirty() and comparator updates can walk two blocks horizontally.
        return loaded() && !world.captureBlockSnapshots
            && !world.restoringBlockSnapshots
            && world.checkChunksExist(x - 2, y, z - 2, x + 2, y, z + 2);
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

    /** A robot may be in two bounding boxes while moving. Only its centre cell provides access. */
    private final class RobotPort {

        private final RobotEntity robot;
        private final double startX;
        private final double startY;
        private final double startZ;
        private final int entityId;

        RobotPort(RobotEntity robot) {
            this.robot = robot;
            startX = robot.posX;
            startY = robot.posY;
            startZ = robot.posZ;
            entityId = robot.getEntityId();
            if (robot != host && (!current() || MinecraftForge.EVENT_BUS.post(new EntityInteractEvent(player(), robot))
                || !current())) {
                throw new IllegalArgumentException("robot removed or protected");
            }
        }

        private boolean current() {
            return robot.canAccessCargo() && robot.world() == world
                && robot.posX == startX
                && robot.posY == startY
                && robot.posZ == startZ
                && robot.getEntityId() == entityId
                && world.getEntityByID(entityId) == robot
                && (robot == host ? world.blockExists(robot.x(), robot.y(), robot.z())
                    : machineAllowed(robot) && robotAtTarget(robot) && present(robot));
        }

        Items.Inventory items() {
            IInventory cargo = robot.robotCargo();
            return Items.machine(
                cargo,
                robot,
                () -> current() && robot.robotCargo() == cargo,
                () -> current() && robot.robotCargo() == cargo
                    && !world.captureBlockSnapshots
                    && !world.restoringBlockSnapshots,
                null);
        }

        Fluids.Port tank() {
            FluidTank tank = robot.tank();
            return new Fluids.Tank(
                tank,
                () -> current() && robot.tank() == tank
                    && !world.captureBlockSnapshots
                    && !world.restoringBlockSnapshots,
                robot::changed);
        }
    }

    private boolean robotAtTarget(RobotEntity robot) {
        return robot != host && robot.world() == world && robot.x() == x && robot.y() == y && robot.z() == z;
    }

    Items.Inventory localCargo() {
        return controller == null ? Items.internal(host.robotCargo()) : controller.items();
    }

    Fluids.Port localTank(IFluidTank tank) {
        if (controller == null) return new Fluids.Tank(tank);
        if (controller.robot.tank() != tank) throw new IllegalArgumentException("unexpected robot tank");
        return controller.tank();
    }

    int slots() {
        List<Items.Port> ports = items(false, 1);
        return ports.isEmpty() ? 0
            : ports.get(0)
                .size();
    }

    int physicalSlots() {
        List<Items.Port> ports = items(false, 1);
        return ports.isEmpty() ? 0 : ((Items.Inventory) ports.get(0)).physicalSize();
    }

    Items.Inventory inventory() {
        List<Items.Port> ports = items(false, 1);
        if (ports.isEmpty()) throw new IllegalArgumentException("no inventory");
        return (Items.Inventory) ports.get(0);
    }

    String inventoryName() {
        Object source = inventory().owner();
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
        return items(allowWorld, MAX_HANDLERS);
    }

    private List<Items.Port> items(boolean allowWorld, int limit) {
        requireAccess();
        List<Items.Port> ports = new ArrayList<>();
        TileEntity target = tile();
        if (target instanceof ComputerTile computer) {
            ports.add(computerPort(computer));
        } else if (target instanceof DeviceTile device) {
            // This controller has passed the owner and Forge checks. Anonymous automation uses the tile instead.
            if (device.isDrive()) {
                ports.add(
                    Items.machine(
                        device.driveInventory(),
                        device,
                        () -> tile() == device && ownerAllows(device),
                        () -> tile() == device && ownerAllows(device) && canNotifyNeighbors(),
                        null));
            }
        } else if (target instanceof IInventory inventory) {
            if (inventory instanceof TileEntityChest && block() instanceof BlockChest chest) {
                inventory = chest(chest);
                if (inventory == null) throw new IllegalArgumentException("chest obstructed");
            }
            ports.add(itemPort(inventory, target));
        }
        // A single-device read must not dispatch interaction events to unrelated entities in the block.
        if (ports.size() < limit) {
            for (Entity entity : entities()) {
                if (entity instanceof RobotEntity robot && robotAtTarget(robot)) {
                    ports.add(new RobotPort(robot).items());
                } else if (entity instanceof IInventory inventory && mayUse(entity)) {
                    ports.add(itemPort(inventory, null));
                }
                if (ports.size() >= limit) break;
            }
        }
        if (tile() != target) throw new IllegalStateException("inventory removed");
        if (ports.isEmpty() && allowWorld && block().getCollisionBoundingBoxFromPool(world, x, y, z) == null) {
            ports.add(new Items.Ground(this));
        }
        return ports;
    }

    int tanks() {
        List<Fluids.Port> ports = fluids(false, 1);
        return ports.isEmpty() ? 0
            : ports.get(0)
                .size();
    }

    Fluids.Port tank() {
        List<Fluids.Port> ports = fluids(false, 1);
        if (ports.isEmpty()) throw new IllegalArgumentException("no fluid container");
        return ports.get(0);
    }

    List<Fluids.Port> fluids(boolean allowWorld) {
        return fluids(allowWorld, MAX_HANDLERS);
    }

    private List<Fluids.Port> fluids(boolean allowWorld, int limit) {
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
        if (ports.size() < limit) {
            for (Entity entity : entities()) {
                if (entity instanceof RobotEntity robot && robotAtTarget(robot)) {
                    ports.add(new RobotPort(robot).tank());
                } else if (entity instanceof IFluidHandler handler && mayUse(entity)) {
                    if (entity instanceof IInventory inventory && !usable(inventory)) {
                        throw new IllegalArgumentException("tank protected");
                    }
                    ports.add(
                        new Fluids.Handler(
                            handler,
                            side,
                            () -> present(entity) && (!(entity instanceof IInventory inventory) || usable(inventory))));
                }
                if (ports.size() >= limit) break;
            }
        }
        if (tile() != target) throw new IllegalStateException("tank removed");
        if (ports.isEmpty() && allowWorld && Fluids.OpenWorld.supported(this)) ports.add(new Fluids.OpenWorld(this));
        return ports;
    }
}
