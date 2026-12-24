/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot;

import java.util.List;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.fluids.FluidTank;

import cofh.api.energy.IEnergyReceiver;
import cpw.mods.fml.common.Optional;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.registry.EntityRegistry;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.MachineState;
import li.cil.oc2.OC2;
import li.cil.oc2.energy.Energy;
import li.cil.oc2.integration.computronics.ComputronicsCards;
import li.cil.oc2.integration.oc.RobotConnection;
import li.cil.oc2.net.Session;
import li.cil.oc2.robot.modules.RobotModules;
import li.cil.oc2.robot.modules.RobotObstructions;
import li.cil.oc2.robot.modules.RobotPlayer;
import li.cil.oc2.rpc.RpcDevice;

/** A mobile computer. Only the server runs a VM, services its peripherals and advances the action queue. */
@Optional.Interface(iface = "cofh.api.energy.IEnergyReceiver", modid = Energy.RF_API)
public final class RobotEntity extends Entity
    implements MachineHost, ComputronicsCards.ColorTarget, IEnergyReceiver, ISidedInventory {

    static final float SIZE = 14f / 16f;
    static final double BASE_OFFSET = (1 - SIZE) / 2;
    private static final int RUNNING = 16;
    private static final int SLOT = 17;
    private static final int COLOR = 18;
    private static final int VALUE = 19;
    private static final int SHELL_COLOR = 20;
    private static final int DEFAULT_COLOR = 0xEEEEFF;
    private static final ForgeDirection[] YAW_TO_FACE = { ForgeDirection.SOUTH, ForgeDirection.WEST,
        ForgeDirection.NORTH, ForgeDirection.EAST };

    private final RobotInventory cargo = new RobotInventory(this);
    private final RobotMotion motion = new RobotMotion();
    private final RobotAnimation animation = new RobotAnimation();
    private final RobotObstructions obstructions = new RobotObstructions();
    private MachineState state = new MachineState(this);
    private final RobotConnection oc = new RobotConnection(this);
    private RobotDevice device;
    private NBTTagCompound suspended;
    private boolean suspending;
    private boolean packing;
    private boolean disposed;
    private boolean hasOrigin;
    private int originDimension;
    private int originX;
    private int originY;
    private int originZ;
    private String name = "";

    public RobotEntity(World world) {
        super(world);
        preventEntitySpawning = true;
        isImmuneToFire = true;
        setSize(SIZE, SIZE);
    }

    public static void register() {
        EntityRegistry.registerModEntity(RobotEntity.class, "robot", 0, OC2.INSTANCE, 80, 1, false);
        MinecraftForge.EVENT_BUS.register(new ChunkListener());
    }

    /** OC2 ownership follows the placing robot. Forge and protection mods still see its real fake-player profile. */
    public static UUID placingOwner(EntityPlayer player) {
        if (player instanceof RobotPlayer actor) return actor.activeOwner();
        return player == null ? null : player.getUniqueID();
    }

    public static boolean canOperate(UUID owner, EntityPlayer player) {
        if (!(player instanceof FakePlayer)) return OC2.canAccess(owner, player);
        // An automated actor must never inherit command permissions, even if its owner is an operator.
        return !player.isDead && (!Config.ownerOnly || owner == null || owner.equals(placingOwner(player)));
    }

    public static boolean place(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side) {
        if (stack == null || stack.stackSize != 1
            || !"robot".equals(Content.id(stack))
            || player == null
            || world == null
            || player.worldObj != world
            || !player.isEntityAlive()
            || side < 0
            || side > 5
            || !world.blockExists(x, y, z)) return false;
        Block block = world.getBlock(x, y, z);
        if (!block.isReplaceable(world, x, y, z)) {
            ForgeDirection face = ForgeDirection.getOrientation(side);
            x += face.offsetX;
            y += face.offsetY;
            z += face.offsetZ;
        }
        if (y < 0 || y >= world.getHeight()
            || !world.blockExists(x, y, z)
            || !player.canPlayerEdit(x, y, z, side, stack)
            || !world.canMineBlock(player, x, y, z)) return false;

        RobotEntity robot = new RobotEntity(world);
        int facing = (MathHelper.floor_double(player.rotationYaw / 90 + 0.5) + 2) & 3;
        robot.setLocationAndAngles(x + 0.5, y + BASE_OFFSET, z + 0.5, facing * 90f, 0);
        if (!world.checkNoEntityCollision(robot.boundingBox)
            || !world.getCollidingBoundingBoxes(robot, robot.boundingBox)
                .isEmpty())
            return false;
        if (world.isRemote) return true;
        robot.state.owner(placingOwner(player));
        robot.calibrate();
        robot.obstructions.observe(robot);
        if (stack.hasDisplayName()) robot.name = stack.getDisplayName();
        if (!robot.cargo.unpack(stack) || !world.spawnEntityInWorld(robot)) {
            robot.setDead();
            return false;
        }
        if (!player.capabilities.isCreativeMode) --stack.stackSize;
        robot.changed();
        world.playSoundAtEntity(robot, "step.stone", 1, 0.8f);
        return true;
    }

    public static ItemStack preconfigured() {
        return RobotInventory.preconfigured();
    }

    public static ItemStack[] itemHardware(ItemStack stack) {
        return RobotInventory.readHardware(stack);
    }

    public static ItemStack[] itemCargo(ItemStack stack) {
        return RobotInventory.readCargo(stack);
    }

    public static ItemStack itemTool(ItemStack stack) {
        return RobotInventory.readTool(stack);
    }

    public static int itemEnergy(ItemStack stack) {
        return RobotInventory.itemEnergy(stack);
    }

    public static int itemEnergy(ItemStack stack, int capacity) {
        return RobotInventory.itemEnergy(stack, capacity);
    }

    public static int chargeItem(ItemStack stack, int amount, boolean simulate) {
        return RobotInventory.charge(stack, amount, simulate);
    }

    @Override
    public MachineState state() {
        return state;
    }

    @Override
    public World world() {
        return worldObj;
    }

    @Override
    public int x() {
        return MathHelper.floor_double(posX);
    }

    @Override
    public int y() {
        return MathHelper.floor_double(posY + height * 0.5);
    }

    @Override
    public int z() {
        return MathHelper.floor_double(posZ);
    }

    @Override
    public ForgeDirection facing() {
        return YAW_TO_FACE[MathHelper.floor_double(rotationYaw / 90 + 0.5) & 3];
    }

    @Override
    public boolean robot() {
        return true;
    }

    @Override
    public boolean canConnectEnergy(ForgeDirection from) {
        return Config.robotsUseEnergy() && canAccessCargo()
            && !worldObj.isRemote
            && worldObj.blockExists(x(), y(), z());
    }

    @Override
    public int receiveEnergy(ForgeDirection from, int maxReceive, boolean simulate) {
        if (maxReceive <= 0 || !canConnectEnergy(from)) return 0;
        return Math.max(0, receiveEnergy(maxReceive, simulate));
    }

    @Override
    public int getEnergyStored(ForgeDirection from) {
        return canConnectEnergy(from) ? energy() : 0;
    }

    @Override
    public int getMaxEnergyStored(ForgeDirection from) {
        return canConnectEnergy(from) ? energyCapacity() : 0;
    }

    @Override
    public IInventory robotCargo() {
        return cargo;
    }

    /** External transfers must also recheck the caller's permissions and this robot's current cell. */
    public boolean canAccessCargo() {
        return available() && addedToChunk;
    }

    private boolean available() {
        return worldObj != null && isEntityAlive() && !packing && !suspending && suspended == null && !disposed;
    }

    // Hoppers supply neither an owner nor their target coordinates. While the robot straddles two
    // cells either hopper could find it. OC2's authenticated RobotPort uses robotCargo() directly.
    private boolean allowsAutomation() {
        if (Config.ownerOnly || !canAccessCargo()
            || worldObj.isRemote
            || worldObj.captureBlockSnapshots
            || worldObj.restoringBlockSnapshots
            || worldObj.getEntityByID(getEntityId()) != this) return false;
        int x = x();
        int y = y();
        int z = z();
        return chunkCoordX == (x >> 4) && chunkCoordZ == (z >> 4)
            && worldObj.blockExists(x, y, z)
            && boundingBox.minX >= x
            && boundingBox.maxX <= x + 1
            && boundingBox.minY >= y
            && boundingBox.maxY <= y + 1
            && boundingBox.minZ >= z
            && boundingBox.maxZ <= z + 1;
    }

    @Override
    public int getSizeInventory() {
        return allowsAutomation() ? cargo.getSizeInventory() : 0;
    }

    @Override
    public int[] getAccessibleSlotsFromSide(int side) {
        int[] slots = new int[side >= 0 && side < 6 ? getSizeInventory() : 0];
        for (int i = 0; i < slots.length; i++) slots[i] = i;
        return slots;
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return slot >= 0 && slot < getSizeInventory() ? cargo.getStackInSlot(slot) : null;
    }

    @Override
    public boolean isItemValidForSlot(int slot, ItemStack stack) {
        // Forge's hopper asks about the whole source stack before splitting it to fit each slot.
        return slot >= 0 && slot < getSizeInventory()
            && stack != null
            && stack.getItem() != null
            && stack.stackSize > 0
            && cargo.isItemValidForSlot(slot, stack);
    }

    @Override
    public boolean canInsertItem(int slot, ItemStack stack, int side) {
        if (side < 0 || side >= 6 || !isItemValidForSlot(slot, stack)) return false;
        ItemStack stored = cargo.getStackInSlot(slot);
        return stored == null || stored.isItemEqual(stack) && ItemStack.areItemStackTagsEqual(stored, stack)
            && stored.stackSize < Math.min(getInventoryStackLimit(), stored.getMaxStackSize());
    }

    @Override
    public boolean canExtractItem(int slot, ItemStack stack, int side) {
        if (side < 0 || side >= 6 || !isItemValidForSlot(slot, stack)) return false;
        ItemStack stored = cargo.getStackInSlot(slot);
        return stored != null && stored.stackSize >= stack.stackSize
            && stored.isItemEqual(stack)
            && ItemStack.areItemStackTagsEqual(stored, stack);
    }

    @Override
    public ItemStack decrStackSize(int slot, int count) {
        return count > 0 && slot >= 0 && slot < getSizeInventory() ? cargo.decrStackSize(slot, count) : null;
    }

    @Override
    public ItemStack getStackInSlotOnClosing(int slot) {
        return decrStackSize(slot, Integer.MAX_VALUE);
    }

    @Override
    public void setInventorySlotContents(int slot, ItemStack stack) {
        if (slot < 0 || slot >= getSizeInventory() || stack != null && !RobotInventory.validCargo(stack)) return;
        cargo.setInventorySlotContents(slot, stack);
    }

    @Override
    public String getInventoryName() {
        return hasCustomInventoryName() ? name : cargo.getInventoryName();
    }

    @Override
    public boolean hasCustomInventoryName() {
        return !name.isEmpty();
    }

    @Override
    public int getInventoryStackLimit() {
        return cargo.getInventoryStackLimit();
    }

    @Override
    public void markDirty() {
        if (allowsAutomation()) cargo.markDirty();
    }

    @Override
    public boolean isUseableByPlayer(EntityPlayer player) {
        return allowsAutomation() && canUse(player);
    }

    @Override
    public void openInventory() {}

    @Override
    public void closeInventory() {}

    public IInventory robotTool() {
        return cargo.tool;
    }

    @Override
    public void saveOCDevices() {
        oc.saveCards();
    }

    @Override
    public void syncOCDevices() {
        oc.sync();
    }

    @Override
    public void addOCDevices(List<RpcDevice> out) {
        oc.addDevices(out);
    }

    @Override
    public void onOCShutdown() {
        oc.shutdown();
    }

    @Override
    public Object visibleDatabase(String address) {
        return oc.visibleDatabase(address);
    }

    public FluidTank tank() {
        return cargo.tank;
    }

    public boolean running() {
        return dataWatcher.getWatchableObjectByte(RUNNING) != 0;
    }

    public int selectedSlot() {
        return dataWatcher.getWatchableObjectByte(SLOT);
    }

    public void setSelectedSlot(int index) {
        int next = MathHelper.clamp_int(index, 0, cargo.getSizeInventory() - 1);
        if (selectedSlot() == next) return;
        dataWatcher.updateObject(SLOT, (byte) next);
        changed();
    }

    public int getStatusColor() {
        return dataWatcher.getWatchableObjectInt(COLOR);
    }

    // The upgrade's native item NBT owns the tint. A watcher only mirrors the active upgrades to tracking clients.
    public int getShellColor() {
        return dataWatcher.getWatchableObjectInt(SHELL_COLOR);
    }

    @Override
    public void setShellColor(int color) {
        int next = color < 0 ? -1 : color & 0xFFFFFF;
        if (getShellColor() != next) dataWatcher.updateObject(SHELL_COLOR, next);
    }

    void setStatusColor(int color) {
        if (getStatusColor() == (color & 0xFFFFFF)) return;
        dataWatcher.updateObject(COLOR, color & 0xFFFFFF);
        changed();
    }

    public float getStatusValue() {
        return dataWatcher.getWatchableObjectFloat(VALUE);
    }

    void setStatusValue(float value) {
        float next = Float.isNaN(value) ? 0f : Math.max(0f, Math.min(1f, value));
        if (getStatusValue() == next) return;
        dataWatcher.updateObject(VALUE, next);
        changed();
    }

    void calibrate() {
        hasOrigin = true;
        originDimension = dimension;
        originX = x();
        originY = y();
        originZ = z();
        changed();
    }

    int[] position() {
        return new int[] { x() - originX, y() - originY, z() - originZ };
    }

    String robotName() {
        return name.isEmpty() ? "Robot-" + machineId().toString()
            .substring(0, 8) : name;
    }

    public void addRobotDevices(List<RpcDevice> out) {
        if (device == null) device = new RobotDevice(this, motion);
        out.add(device.rpc());
        RobotModules.addDevices(this, out);
    }

    void completed(int actionId, RobotMotion.Result result) {
        if (device != null) device.completed(actionId, result);
    }

    @Override
    public boolean canUse(EntityPlayer player) {
        return player != null && available()
            && player.isEntityAlive()
            && worldObj == player.worldObj
            && getDistanceSqToEntity(player) <= 64
            && (worldObj.isRemote || canOperate(owner(), player));
    }

    @Override
    public void changed() {
        if (worldObj == null || worldObj.isRemote || !addedToChunk) return;
        markChunk(chunkCoordX, chunkCoordZ);
        // World updates chunk membership only after onUpdate. Both sides must be saved after crossing.
        int cx = x() >> 4;
        int cz = z() >> 4;
        if (cx != chunkCoordX || cz != chunkCoordZ) markChunk(cx, cz);
    }

    private void markChunk(int cx, int cz) {
        if (worldObj.getChunkProvider()
            .chunkExists(cx, cz)) {
            worldObj.getChunkFromChunkCoords(cx, cz)
                .setChunkModified();
        }
    }

    @Override
    protected void entityInit() {
        dataWatcher.addObject(RUNNING, (byte) 0);
        dataWatcher.addObject(SLOT, (byte) 0);
        dataWatcher.addObject(COLOR, DEFAULT_COLOR);
        dataWatcher.addObject(VALUE, 1f);
        dataWatcher.addObject(SHELL_COLOR, -1);
    }

    @Override
    public boolean interactFirst(EntityPlayer player) {
        if (worldObj.isRemote || !canUse(player)) return true;
        boolean wrench = Content.isWrench(player.getHeldItem());
        if (player.isSneaking()) {
            if (wrench) pack(player);
            else machine().start();
        } else {
            OC2.open(this, player, !wrench);
        }
        return true;
    }

    @Override
    public boolean hitByEntity(Entity attacker) {
        if (!worldObj.isRemote && attacker instanceof EntityPlayer player
            && player.capabilities.isCreativeMode
            && canUse(player)) pack(player);
        return true;
    }

    @Override
    public ItemStack getPickedResult(MovingObjectPosition hit) {
        return Content.stack("robot");
    }

    private void pack(EntityPlayer player) {
        packing = true;
        try {
            if (!machine().prepareRemoval()) {
                player.addChatMessage(new ChatComponentTranslation("message.oc2.machine_write_failed"));
                return;
            }
            // Close every container before copying its slots. No stale C0E packet may take a second copy.
            for (Object viewer : worldObj.playerEntities.toArray()) {
                if (viewer instanceof EntityPlayerMP user && user.openContainer instanceof Session session
                    && session.host == this) user.closeScreen();
            }
            machine().stop();
            saveInstalledDevices();
            ItemStack item = cargo.pack(name);
            if (item == null) {
                player.addChatMessage(new ChatComponentTranslation("message.oc2.robot.too_large"));
                return;
            }
            EntityItem drop = new EntityItem(worldObj, posX, posY, posZ, item);
            drop.delayBeforeCanPickup = 10;
            if (worldObj.spawnEntityInWorld(drop)) {
                setDead();
                worldObj.playSoundAtEntity(this, "dig.stone", 1, 0.8f);
            }
        } finally {
            packing = false;
        }
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (isDead) return;
        motionX = motionY = motionZ = 0;
        if (worldObj.isRemote) {
            animation.tick(this);
            return;
        }
        // Forge can revive the same instance from its dormant chunk cache.
        if (suspended != null) {
            state = new MachineState(this);
            device = null;
            state.read(suspended);
            oc.read(suspended);
            suspended = null;
        }
        if (!hasOrigin || dimension != originDimension) {
            calibrate();
            motion.reset();
        }
        oc.tick();
        state.tick();
        if (isDead || suspended != null) return;
        boolean active = machine().isRunning() || machine().isStarting();
        if (!active && (running() || motion.count() > 0)) {
            motion.stop();
            setStatusColor(DEFAULT_COLOR);
            setStatusValue(1f);
        }
        if (active != running()) {
            dataWatcher.updateObject(RUNNING, (byte) (active ? 1 : 0));
            changed();
        }
        if (motion.count() > 0) {
            motion.tick(this);
            changed();
        }
        if (!isDead && suspended == null) obstructions.observe(this);
    }

    @Override
    public boolean canBeCollidedWith() {
        return !isDead;
    }

    @Override
    public AxisAlignedBB getBoundingBox() {
        return isDead ? null : boundingBox;
    }

    @Override
    public AxisAlignedBB getCollisionBox(Entity other) {
        return other.canBePushed() && !other.noClip && !other.isDead ? other.boundingBox : null;
    }

    @Override
    public boolean isPushedByWater() {
        return false;
    }

    @Override
    protected boolean canTriggerWalking() {
        return false;
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void setPositionAndRotation2(double x, double y, double z, float yaw, float pitch, int steps) {
        animation.target(this, x, y, z, yaw, steps);
    }

    public float topOffset(float partialTick) {
        return animation.topOffset(partialTick);
    }

    public float baseOffset(float partialTick) {
        return animation.baseOffset(partialTick);
    }

    public float topRotation(float partialTick) {
        return animation.topRotation(partialTick);
    }

    @Override
    public void setDead() {
        if (!isDead) changed();
        super.setDead();
        if (!disposed && worldObj != null && !worldObj.isRemote && suspended == null) {
            disposed = true;
            machine().stop();
            state.dispose();
            oc.dispose();
        }
    }

    private void suspend() {
        if (isDead || disposed || suspending || suspended != null) return;
        // OC and module save callbacks may attempt a transfer before the snapshot is complete.
        suspending = true;
        try {
            obstructions.reset();
            NBTTagCompound snapshot = new NBTTagCompound();
            oc.write(snapshot);
            state.write(snapshot);
            suspended = snapshot;
            state.dispose();
            oc.dispose();
        } finally {
            suspending = false;
        }
    }

    @Override
    public void travelToDimension(int target) {
        // Vanilla removes the source before serializing it for the destination.
        if (!worldObj.isRemote) suspend();
        super.travelToDimension(target);
    }

    @Override
    protected void writeEntityToNBT(NBTTagCompound tag) {
        NBTTagCompound machine = suspended;
        if (machine == null) {
            machine = new NBTTagCompound();
            oc.write(machine);
            state.write(machine);
        }
        tag.setTag("Machine", machine);
        cargo.write(tag);
        tag.setTag("Commands", motion.write());
        tag.setByte("Selected", (byte) selectedSlot());
        tag.setInteger("Color", getStatusColor());
        tag.setFloat("Value", getStatusValue());
        tag.setString("RobotName", name);
        if (hasOrigin) {
            tag.setInteger("OriginDimension", originDimension);
            tag.setInteger("OriginX", originX);
            tag.setInteger("OriginY", originY);
            tag.setInteger("OriginZ", originZ);
        }
    }

    @Override
    protected void readEntityFromNBT(NBTTagCompound tag) {
        obstructions.reset();
        suspended = null;
        packing = false;
        disposed = false;
        device = null;
        NBTTagCompound machine = tag.getCompoundTag("Machine");
        state.read(machine);
        oc.read(machine);
        cargo.read(tag);
        motion.read(tag.getCompoundTag("Commands"));
        setSelectedSlot(tag.getByte("Selected"));
        setStatusColor(tag.hasKey("Color") ? tag.getInteger("Color") : DEFAULT_COLOR);
        setStatusValue(tag.hasKey("Value") ? tag.getFloat("Value") : 1f);
        name = tag.getString("RobotName");
        hasOrigin = validOrigin(tag);
        originDimension = tag.getInteger("OriginDimension");
        originX = tag.getInteger("OriginX");
        originY = tag.getInteger("OriginY");
        originZ = tag.getInteger("OriginZ");
    }

    static boolean validOrigin(NBTTagCompound tag) {
        return tag.hasKey("OriginDimension", 3) && tag.hasKey("OriginX", 3)
            && tag.hasKey("OriginY", 3)
            && tag.hasKey("OriginZ", 3)
            && Math.abs((long) tag.getInteger("OriginX")) <= 30_000_000L
            && Math.abs((long) tag.getInteger("OriginZ")) <= 30_000_000L;
    }

    /** In 1.7.10 chunk unload is not an entity removal; it happens immediately before the final save. */
    public static final class ChunkListener {

        @SubscribeEvent
        public void onChunkUnload(ChunkEvent.Unload event) {
            if (event.world.isRemote) return;
            for (List<?> section : event.getChunk().entityLists) {
                for (Object entity : section) {
                    if (entity instanceof RobotEntity robot) robot.suspend();
                }
            }
        }
    }
}
