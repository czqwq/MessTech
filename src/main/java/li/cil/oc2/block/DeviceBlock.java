/* SPDX-License-Identifier: MIT */

package li.cil.oc2.block;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.BlockFence;
import net.minecraft.block.BlockWall;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.Content;
import li.cil.oc2.MachineState;
import li.cil.oc2.OC2;
import li.cil.oc2.bus.BusCable;
import li.cil.oc2.bus.BusShape;
import li.cil.oc2.client.render.OC2Renderers;
import li.cil.oc2.device.redstone.RedstoneDevices;
import li.cil.oc2.ethernet.NetworkDevices;
import li.cil.oc2.gui.MachineContainer;
import li.cil.oc2.inet.InternetGateway;
import li.cil.oc2.recipe.Recipes;
import li.cil.oc2.robot.RobotEntity;
import li.cil.oc2.storage.StorageDevices;

/** Separate registered blocks share Forge placement, interaction, harvesting and signal hooks. */
public final class DeviceBlock extends BlockContainer {

    private final String kind;
    private final DeviceShape[] shapes = new DeviceShape[16];

    public DeviceBlock(String kind) {
        super(Material.iron);
        this.kind = kind;
        setBlockName("oc2." + kind);
        setCreativeTab(Content.TAB);
        setStepSound(soundTypeMetal);
        if ("creative_energy".equals(kind)) setBlockUnbreakable().setResistance(6000000);
        else setHardness(1.5f).setResistance(10);
        for (int meta = 0; meta < shapes.length; meta++) shapes[meta] = new DeviceShape(kind, meta);
    }

    public String kind() {
        return kind;
    }

    @Override
    public TileEntity createNewTileEntity(World world, int metadata) {
        return "computer".equals(kind) ? new ComputerTile() : new DeviceTile(kind);
    }

    @Override
    public boolean isOpaqueCube() {
        return false;
    }

    @Override
    public boolean renderAsNormalBlock() {
        return false;
    }

    @Override
    public int getRenderType() {
        return OC2.PROXY == null ? 0 : OC2.PROXY.renderId();
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerBlockIcons(IIconRegister register) {
        blockIcon = OC2Renderers.registerIcons(register, kind);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void getSubBlocks(Item item, CreativeTabs tab, List<ItemStack> list) {
        super.getSubBlocks(item, tab, list);
        if ("computer".equals(kind)) {
            if (Recipes.clientComputerAvailable(false, false)) list.add(MachineState.preconfigured(false, false));
            if (Recipes.clientComputerAvailable(true, false)) list.add(MachineState.preconfigured(true, false));
            if (Recipes.clientComputerAvailable(false, true)) list.add(MachineState.preconfigured(false, true));
        }
    }

    private DeviceTile tile(IBlockAccess world, int x, int y, int z) {
        if (world instanceof World level && !level.blockExists(x, y, z)) return null;
        return world.getTileEntity(x, y, z) instanceof DeviceTile device && !device.isInvalid()
            && kind.equals(device.kind()) ? device : null;
    }

    @Override
    public int getLightValue(IBlockAccess world, int x, int y, int z) {
        if (!"projector".equals(kind)) return 0;
        DeviceTile device = tile(world, x, y, z);
        return device != null && device.active() ? 8 : 0;
    }

    @Override
    public ItemStack getPickBlock(MovingObjectPosition target, World world, int x, int y, int z, EntityPlayer player) {
        if ("bus_cable".equals(kind)) {
            DeviceTile device = tile(world, x, y, z);
            if (device != null) return BusCable.pick(device, target);
        }
        return super.getPickBlock(target, world, x, y, z, player);
    }

    private boolean sixSides() {
        return switch (kind) {
            case "network_connector", "terminal", "flash_drive", "projector" -> true;
            default -> false;
        };
    }

    @Override
    public boolean isSideSolid(IBlockAccess world, int x, int y, int z, ForgeDirection side) {
        int meta = world.getBlockMetadata(x, y, z);
        ForgeDirection face = DeviceOrientation.facing(kind, meta);
        return switch (kind) {
            case "computer" -> side != face;
            case "bus_cable", "network_connector" -> false;
            case "terminal", "flash_drive" -> side == face.getOpposite();
            case "keyboard" -> side == ForgeDirection.DOWN;
            case "projector" -> {
                ForgeDirection top = DeviceOrientation.up(kind, meta);
                yield side == face.getOpposite() || side == top || side == top.getOpposite();
            }
            default -> true;
        };
    }

    @Override
    public boolean canPlaceBlockOnSide(World world, int x, int y, int z, int side) {
        if (!super.canPlaceBlockOnSide(world, x, y, z, side)) return false;
        if (!"network_connector".equals(kind)) return true;
        ForgeDirection face = ForgeDirection.getOrientation(side);
        return face != ForgeDirection.UNKNOWN && world.blockExists(x - face.offsetX, y - face.offsetY, z - face.offsetZ)
            && canSupportConnector(world, x, y, z, face);
    }

    /** A missing neighboring chunk is not evidence that the block supporting an existing cable was removed. */
    public static boolean canSupportConnector(IBlockAccess world, int x, int y, int z, ForgeDirection face) {
        if (face == null || face == ForgeDirection.UNKNOWN) return false;
        int bx = x - face.offsetX, by = y - face.offsetY, bz = z - face.offsetZ;
        // IBlockAccess.getHeight is stripped on the dedicated 1.7.10 server.
        if (by < 0 || by >= 256) return false;
        if (world instanceof World level && !level.blockExists(bx, by, bz)) return true;
        if (world.isSideSolid(bx, by, bz, face, false)) return true;
        Block backing = world.getBlock(bx, by, bz);
        return face == ForgeDirection.UP && (backing instanceof BlockFence || backing instanceof BlockWall);
    }

    @Override
    public int onBlockPlaced(World world, int x, int y, int z, int side, float u, float v, float w, int meta) {
        return sixSides() && side >= 0 && side < 6 ? side : ForgeDirection.NORTH.ordinal();
    }

    @Override
    public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase placer, ItemStack stack) {
        if (world.isRemote) return;
        DeviceTile device = tile(world, x, y, z);
        if (device == null) return;
        if (placer != null && !sixSides() && rotatable()) {
            ForgeDirection front = DevicePlacement.horizontal(placer.rotationYaw);
            world.setBlockMetadataWithNotify(x, y, z, front.ordinal(), 2);
        }
        device.placed(placer instanceof EntityPlayer player ? player : null, stack);
    }

    @Override
    public AxisAlignedBB getCollisionBoundingBoxFromPool(World world, int x, int y, int z) {
        // The metadata of a replaceable block cannot tell us the orientation of a new thin device.
        // Its ItemBlock checks the final shape just before placing it.
        if (world.getBlock(x, y, z) != this)
            return sixSides() ? null : shapes[ForgeDirection.NORTH.ordinal()].bounds(x, y, z);
        if ("bus_cable".equals(kind)) {
            DeviceTile device = tile(world, x, y, z);
            if (device != null) return BusShape.bounds(world, device);
        }
        return shapes[world.getBlockMetadata(x, y, z) & 15].bounds(x, y, z);
    }

    public boolean canFit(World world, int x, int y, int z, int meta, Entity placer) {
        return !sixSides() || shapes[meta & 15].canFit(world, x, y, z, placer);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public AxisAlignedBB getSelectedBoundingBoxFromPool(World world, int x, int y, int z) {
        return getCollisionBoundingBoxFromPool(world, x, y, z);
    }

    @Override
    public void addCollisionBoxesToList(World world, int x, int y, int z, AxisAlignedBB mask, List<AxisAlignedBB> list,
        Entity entity) {
        if ("bus_cable".equals(kind)) {
            DeviceTile device = tile(world, x, y, z);
            if (device != null) {
                BusShape.collisions(world, device, mask, list);
                return;
            }
        }
        shapes[world.getBlockMetadata(x, y, z) & 15].collisions(x, y, z, mask, list);
    }

    @Override
    public MovingObjectPosition collisionRayTrace(World world, int x, int y, int z, Vec3 start, Vec3 end) {
        if ("bus_cable".equals(kind)) {
            DeviceTile device = tile(world, x, y, z);
            if (device != null) return BusShape.ray(world, device, start, end);
        }
        return shapes[world.getBlockMetadata(x, y, z) & 15].ray(x, y, z, start, end);
    }

    @Override
    public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player, int side, float hitX,
        float hitY, float hitZ) {
        DeviceTile device = tile(world, x, y, z);
        if (device == null) return false;
        ItemStack held = player.getCurrentEquippedItem();
        String item = Content.id(held);
        if ("manual".equals(item)) return true;
        if (!"bus_cable".equals(kind) && "bus_interface".equals(item)) return false;
        if (!device.canUse(player)) {
            if (!world.isRemote) player.addChatMessage(new ChatComponentTranslation("message.oc2.access_denied"));
            return true;
        }
        boolean wrench = Content.isWrench(held);
        boolean dismantle = wrench && player.isSneaking();
        if ("bus_cable".equals(kind) && BusCable.activate(device, player, side, hitX, hitY, hitZ)) return true;
        if ("network_connector".equals(kind) && (!dismantle || !NetworkDevices.connections(device)
            .isEmpty()) && NetworkDevices.activate(device, player)) return true;
        if (dismantle) {
            // Go through the normal Forge BreakEvent, including claim protection and creative handling.
            if (!world.isRemote && player instanceof EntityPlayerMP mp
                && world.canMineBlock(player, x, y, z)
                && player.canPlayerEdit(x, y, z, side, held)
                && (player.capabilities.isCreativeMode || getBlockHardness(world, x, y, z) >= 0)) {
                mp.theItemInWorldManager.tryHarvestBlock(x, y, z);
            }
            return true;
        }
        // The OC2 Scrench rotates the top/bottom before opening a case or gateway. Keep the existing
        // GUI action for other mods' tools and all faces of the serial terminal.
        boolean hasToolGui = device instanceof ComputerTile || "internet_gateway".equals(kind);
        if (wrench && (side == 0 || side == 1)
            && rotatable()
            && !"terminal".equals(kind)
            && (!hasToolGui || "wrench".equals(item))) {
            if (!world.isRemote && world.canMineBlock(player, x, y, z) && player.canPlayerEdit(x, y, z, side, held)) {
                rotateBlock(world, x, y, z, ForgeDirection.getOrientation(side));
            }
            return true;
        }
        if (device instanceof ComputerTile computer) {
            if (!world.isRemote) {
                if (player.isSneaking()) computer.machine()
                    .start();
                else OC2.open(computer, player, !wrench);
            }
            return true;
        }
        if ("terminal".equals(kind) || "keyboard".equals(kind) && !wrench) {
            if (device.keyboardBlocked()) return true;
            int id = "terminal".equals(kind)
                ? (wrench ? MachineContainer.REMOTE_TERMINAL_SETTINGS : MachineContainer.REMOTE_TERMINAL)
                : MachineContainer.KEYBOARD;
            if (!world.isRemote) player.openGui(OC2.INSTANCE, id, world, x, y, z);
            return true;
        }
        if ("internet_gateway".equals(kind)) return InternetGateway.activate(device, player);
        if (!device.isDrive()) return false;
        IInventory drive = device.driveInventory();
        boolean eject = player.isSneaking();
        if (eject) {
            if (drive.getStackInSlot(0) == null && !device.active()) return false;
        } else if (!drive.isItemValidForSlot(0, held)) return false;
        if (world.isRemote) return true;
        String error = changeMedium(
            drive,
            player.inventory,
            eject ? null : held,
            player.capabilities.isCreativeMode,
            stack -> player.dropPlayerItemWithRandomChoice(stack, false));
        if (error != null) {
            player.addChatMessage(new ChatComponentTranslation(error));
            device.sync();
        } else
            if (player instanceof EntityPlayerMP mp && mp.playerNetServerHandler != null && mp.openContainer != null) {
                // C08 silently updates the container cache after activation and only resends the held slot.
                mp.openContainer.detectAndSendChanges();
            }
        return true;
    }

    /** A null replacement ejects. A refused write must leave both the old medium and the held item in place. */
    static String changeMedium(IInventory drive, InventoryPlayer inventory, ItemStack replacement, boolean creative,
        Consumer<ItemStack> drop) {
        ItemStack old = drive.getStackInSlot(0);
        // Media do not stack. Reuse the consumed item's slot even if the rest of the inventory is full.
        int destination = !creative && replacement != null && replacement.stackSize == 1 ? inventory.currentItem
            : inventory.getFirstEmptyStack();
        // Vanilla's addItemStackToInventory discards overflow in creative, including the disk's storage reference.
        if (old != null && creative && destination < 0) return "message.oc2.media_no_space";

        ItemStack next = ItemStack.copyItemStack(replacement);
        if (next != null) next.stackSize = 1;
        // The drive flushes the old stack (possibly updating its NBT) before accepting the replacement.
        drive.setInventorySlotContents(0, next);
        if (drive.getStackInSlot(0) != next) return "message.oc2.media_write_failed";

        if (next != null && !creative) inventory.decrStackSize(inventory.currentItem, 1);
        if (old != null) {
            if (destination >= 0) inventory.setInventorySlotContents(destination, old);
            else drop.accept(old);
        }
        inventory.markDirty();
        return null;
    }

    private boolean rotatable() {
        return switch (kind) {
            case "bus_cable", "creative_energy", "network_connector", "transposer" -> false;
            default -> true;
        };
    }

    @Override
    public ForgeDirection[] getValidRotations(World world, int x, int y, int z) {
        if (!rotatable()) return new ForgeDirection[0];
        return sixSides() ? ForgeDirection.VALID_DIRECTIONS.clone()
            : new ForgeDirection[] { ForgeDirection.UP, ForgeDirection.DOWN };
    }

    @Override
    public boolean rotateBlock(World world, int x, int y, int z, ForgeDirection axis) {
        if (axis == null || axis == ForgeDirection.UNKNOWN || !rotatable() || !sixSides() && axis.offsetY == 0)
            return false;
        DeviceTile device = tile(world, x, y, z);
        if (device == null) return false;
        int current = world.getBlockMetadata(x, y, z);
        ForgeDirection next = DeviceOrientation.facing(kind, current)
            .getRotation(axis);
        ForgeDirection top = DeviceOrientation.up(kind, current)
            .getRotation(axis);
        int rotated = DeviceOrientation.encode(kind, next, top);
        if (rotated == current) return false;
        if (world.isRemote) return true;
        if (!world.setBlockMetadataWithNotify(x, y, z, rotated, 3)) return false;
        device.busChanged();
        RedstoneDevices.refresh(device);
        device.sync();
        return true;
    }

    @Override
    public boolean canHarvestBlock(EntityPlayer player, int meta) {
        return !"creative_energy".equals(kind);
    }

    @Override
    public boolean canSilkHarvest(World world, EntityPlayer player, int x, int y, int z, int meta) {
        // The silk touch fast path would bypass the inventory and the individual parts of a cable.
        return false;
    }

    @Override
    public boolean removedByPlayer(World world, EntityPlayer player, int x, int y, int z, boolean willHarvest) {
        if (!world.isRemote) {
            DeviceTile device = tile(world, x, y, z);
            if (device != null && !RobotEntity.canOperate(device.owner(), player)) {
                player.addChatMessage(new ChatComponentTranslation("message.oc2.access_denied"));
                world.markBlockForUpdate(x, y, z);
                return false;
            }
            if ("creative_energy".equals(kind) && !player.capabilities.isCreativeMode) return false;
            if (device instanceof ComputerTile computer && !computer.machine()
                .prepareRemoval()) {
                player.addChatMessage(new ChatComponentTranslation("message.oc2.machine_write_failed"));
                computer.sync();
                return false;
            }
            if (device != null && device.isDrive() && !StorageDevices.prepareRemoval(device)) {
                player.addChatMessage(new ChatComponentTranslation("message.oc2.media_write_failed"));
                device.sync();
                return false;
            }
            // Forge normally removes the tile before harvestBlock. Delay removal until the drop is built.
            if (willHarvest) return true;
            if (player.capabilities.isCreativeMode && device != null
                && (Content.isWrench(player.getHeldItem())
                    || device instanceof ComputerTile computer && containsParts(computer.hardware()))) {
                dropBlockAsItem(world, x, y, z, world.getBlockMetadata(x, y, z), 0);
            }
        }
        return super.removedByPlayer(world, player, x, y, z, willHarvest);
    }

    private static boolean containsParts(IInventory hardware) {
        for (int i = 0; i < hardware.getSizeInventory(); ++i) if (hardware.getStackInSlot(i) != null) return true;
        return false;
    }

    @Override
    public void harvestBlock(World world, EntityPlayer player, int x, int y, int z, int meta) {
        if (world.getBlock(x, y, z) != this) return;
        TileEntity original = world.getTileEntity(x, y, z);
        super.harvestBlock(world, player, x, y, z, meta);
        if (world.getBlock(x, y, z) == this && original == world.getTileEntity(x, y, z)) world.setBlockToAir(x, y, z);
    }

    @Override
    public void dropBlockAsItemWithChance(World world, int x, int y, int z, int meta, float chance, int fortune) {
        if (world.isRemote || world.restoringBlockSnapshots) return;
        if (tile(world, x, y, z) instanceof ComputerTile computer) {
            computer.saveInstalledDevices();
            computer.machine()
                .stop();
        }
        super.dropBlockAsItemWithChance(world, x, y, z, meta, chance, fortune);
    }

    @Override
    public ArrayList<ItemStack> getDrops(World world, int x, int y, int z, int meta, int fortune) {
        ArrayList<ItemStack> drops = new ArrayList<>();
        if ("creative_energy".equals(kind)) return drops;
        DeviceTile device = tile(world, x, y, z);
        if ("bus_cable".equals(kind) && device != null) return BusCable.drops(device);
        ItemStack item = Content.stack(kind);
        drops.add(item);
        if (device == null) return drops;
        NBTTagCompound portable = new NBTTagCompound();
        device.writePortable(portable);
        if (!portable.hasNoTags()) item.setTagCompound(portable);
        if (device instanceof ComputerTile computer && (computer.state()
            .hasInactiveHardware() || !Content.fitsPacket(item))) {
            portable.removeTag("Hardware");
            if (portable.hasNoTags()) item.setTagCompound(null);
            IInventory hardware = computer.hardware();
            for (int i = 0; i < hardware.getSizeInventory(); ++i) {
                ItemStack part = hardware.getStackInSlot(i);
                if (part != null) drops.add(part.copy());
            }
        } else if (portable.hasKey("transposerItems", 9) && !Content.fitsPacket(item)) {
            NBTTagList items = portable.getTagList("transposerItems", 10);
            for (int i = 0; i < items.tagCount(); ++i) {
                ItemStack recovered = ItemStack.loadItemStackFromNBT(items.getCompoundTagAt(i));
                if (recovered != null) drops.add(recovered);
            }
            portable.removeTag("transposerItems");
            if (portable.hasNoTags()) item.setTagCompound(null);
        }
        return drops;
    }

    @Override
    public void breakBlock(World world, int x, int y, int z, Block block, int meta) {
        if (!world.isRemote && !world.restoringBlockSnapshots) {
            DeviceTile device = tile(world, x, y, z);
            if (device != null) {
                // Direct world replacements can skip harvesting. Retire the guest before invalidate()
                // treats the missing case like a dormant chunk. Forge may still roll back a captured edit.
                if (!world.captureBlockSnapshots && device instanceof ComputerTile computer) {
                    computer.machine()
                        .discardState();
                }
                if ("network_connector".equals(kind)) NetworkDevices.broken(device);
                // Removable media travel separately, even on a forced or creative removal.
                if (device.isDrive()) {
                    ItemStack medium = device.removeMediumOnBreak();
                    if (medium != null) dropBlockAsItem(world, x, y, z, medium);
                }
            }
        }
        super.breakBlock(world, x, y, z, block, meta);
        RedstoneDevices.removed(world, x, y, z, this);
    }

    @Override
    public void onNeighborBlockChange(World world, int x, int y, int z, Block block) {
        if (world.isRemote) return;
        DeviceTile device = tile(world, x, y, z);
        if (device == null) return;
        device.busChanged();
        if (canProvidePower()) RedstoneDevices.neighborChanged(device);
    }

    @Override
    public boolean canProvidePower() {
        return RedstoneDevices.provides(kind);
    }

    @Override
    public boolean shouldCheckWeakPower(IBlockAccess world, int x, int y, int z, int side) {
        return false;
    }

    @Override
    public int isProvidingWeakPower(IBlockAccess world, int x, int y, int z, int side) {
        return canProvidePower() ? RedstoneDevices.power(world, x, y, z, side) : 0;
    }

    @Override
    public int isProvidingStrongPower(IBlockAccess world, int x, int y, int z, int side) {
        return isProvidingWeakPower(world, x, y, z, side);
    }
}
