/* SPDX-License-Identifier: MIT */

package li.cil.oc2.block;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.MathHelper;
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

/** Separate registered blocks share Forge placement, interaction, harvesting and signal hooks. */
public final class DeviceBlock extends BlockContainer {

    private static final ForgeDirection[] PLACEMENT = { ForgeDirection.NORTH, ForgeDirection.EAST, ForgeDirection.SOUTH,
        ForgeDirection.WEST };
    private final String kind;
    private final DeviceShape[] shapes = new DeviceShape[6];

    public DeviceBlock(String kind) {
        super(Material.iron);
        this.kind = kind;
        setBlockName("oc2." + kind);
        setCreativeTab(Content.TAB);
        setStepSound(soundTypeMetal);
        if ("creative_energy".equals(kind)) setBlockUnbreakable().setResistance(6000000);
        else setHardness(1.5f).setResistance(10);
        for (ForgeDirection face : ForgeDirection.VALID_DIRECTIONS)
            shapes[face.ordinal()] = new DeviceShape(kind, face);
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
            list.add(MachineState.preconfigured(false, false));
            list.add(MachineState.preconfigured(true, false));
            if (Recipes.clientLinuxAvailable()) list.add(MachineState.preconfigured(false, true));
        }
    }

    private DeviceTile tile(IBlockAccess world, int x, int y, int z) {
        if (world instanceof World level && !level.blockExists(x, y, z)) return null;
        return world.getTileEntity(x, y, z) instanceof DeviceTile device && !device.isInvalid()
            && kind.equals(device.kind()) ? device : null;
    }

    private ForgeDirection facing(IBlockAccess world, int x, int y, int z) {
        return facing(kind, world.getBlockMetadata(x, y, z));
    }

    static ForgeDirection facing(String kind, int meta) {
        ForgeDirection face = ForgeDirection.getOrientation(meta);
        if (face == ForgeDirection.UNKNOWN || face.offsetY != 0 && !sixSides(kind)) return ForgeDirection.NORTH;
        return face;
    }

    private boolean sixSides() {
        return sixSides(kind);
    }

    private static boolean sixSides(String kind) {
        return switch (kind) {
            case "network_connector", "terminal", "flash_drive", "projector" -> true;
            default -> false;
        };
    }

    @Override
    public boolean isSideSolid(IBlockAccess world, int x, int y, int z, ForgeDirection side) {
        ForgeDirection face = facing(world, x, y, z);
        return switch (kind) {
            case "computer" -> side != face;
            case "bus_cable", "network_connector" -> false;
            case "terminal", "flash_drive" -> side == face.getOpposite();
            case "keyboard" -> side == ForgeDirection.DOWN;
            case "projector" -> side == face.getOpposite()
                || (face.offsetY == 0 ? side.offsetY != 0 : side.offsetZ != 0);
            default -> true;
        };
    }

    @Override
    public boolean canPlaceBlockOnSide(World world, int x, int y, int z, int side) {
        if (!super.canPlaceBlockOnSide(world, x, y, z, side)) return false;
        if (!"network_connector".equals(kind)) return true;
        ForgeDirection face = ForgeDirection.getOrientation(side);
        if (face == ForgeDirection.UNKNOWN) return false;
        int bx = x - face.offsetX, by = y - face.offsetY, bz = z - face.offsetZ;
        return world.blockExists(bx, by, bz) && world.isSideSolid(bx, by, bz, face, false);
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
        if (placer != null && !sixSides() && !"bus_cable".equals(kind)) {
            ForgeDirection front = PLACEMENT[MathHelper.floor_double(placer.rotationYaw * 4.0 / 360.0 + 0.5) & 3];
            world.setBlockMetadataWithNotify(x, y, z, front.ordinal(), 2);
        }
        device.placed(placer instanceof EntityPlayer player ? player : null, stack);
    }

    @Override
    public AxisAlignedBB getCollisionBoundingBoxFromPool(World world, int x, int y, int z) {
        // World.canPlaceEntityOnSide also calls this for a position before it contains this block.
        if (world.getBlock(x, y, z) != this) return shapes[ForgeDirection.NORTH.ordinal()].bounds(x, y, z);
        if ("bus_cable".equals(kind)) {
            DeviceTile device = tile(world, x, y, z);
            if (device != null) return BusShape.bounds(world, device);
        }
        return shapes[facing(world, x, y, z).ordinal()].bounds(x, y, z);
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
        shapes[facing(world, x, y, z).ordinal()].collisions(x, y, z, mask, list);
    }

    @Override
    public MovingObjectPosition collisionRayTrace(World world, int x, int y, int z, Vec3 start, Vec3 end) {
        if ("bus_cable".equals(kind)) {
            DeviceTile device = tile(world, x, y, z);
            if (device != null) return BusShape.ray(world, device, start, end);
        }
        return shapes[facing(world, x, y, z).ordinal()].ray(x, y, z, start, end);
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
        if (device instanceof ComputerTile computer) {
            if (!world.isRemote) {
                if (player.isSneaking() && held == null) computer.machine()
                    .start();
                else OC2.open(computer, player, !wrench);
            }
            return true;
        }
        if ("terminal".equals(kind) || "keyboard".equals(kind) && !wrench) {
            int id = "terminal".equals(kind)
                ? (wrench ? MachineContainer.REMOTE_TERMINAL_SETTINGS : MachineContainer.REMOTE_TERMINAL)
                : MachineContainer.KEYBOARD;
            if (!world.isRemote) player.openGui(OC2.INSTANCE, id, world, x, y, z);
            return true;
        }
        if ("internet_gateway".equals(kind)) return InternetGateway.activate(device, player);
        if (wrench && rotatable()) {
            if (!world.isRemote && world.canMineBlock(player, x, y, z) && player.canPlayerEdit(x, y, z, side, held)) {
                ForgeDirection axis = sixSides() ? ForgeDirection.getOrientation(side) : ForgeDirection.UP;
                if (!rotateBlock(world, x, y, z, axis)) {
                    rotateBlock(world, x, y, z, device.facing().offsetY != 0 ? ForgeDirection.EAST : ForgeDirection.UP);
                }
            }
            return true;
        }
        if (device.getSizeInventory() == 0) return false;
        if (held == null) {
            if (device.getStackInSlot(0) == null && !device.active()) return false;
            if (!world.isRemote) {
                ItemStack medium = device.decrStackSize(0, 1);
                if (medium != null && !player.inventory.addItemStackToInventory(medium))
                    player.dropPlayerItemWithRandomChoice(medium, false);
            }
            return true;
        }
        if (held.stackSize <= 0 || !device.isItemValidForSlot(0, held) || device.active()) return false;
        if (!world.isRemote && device.getStackInSlot(0) == null) {
            ItemStack medium = held.copy();
            medium.stackSize = 1;
            device.setInventorySlotContents(0, medium);
            if (device.getStackInSlot(0) == medium && !player.capabilities.isCreativeMode) {
                player.inventory.decrStackSize(player.inventory.currentItem, 1);
                player.inventory.markDirty();
            }
        }
        return true;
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
        if (axis == null || !rotatable() || !sixSides() && axis.offsetY == 0) return false;
        DeviceTile device = tile(world, x, y, z);
        if (device == null) return false;
        ForgeDirection next = device.facing()
            .getRotation(axis);
        if (next == device.facing() || next == ForgeDirection.UNKNOWN) return false;
        if (world.isRemote) return true;
        if (!world.setBlockMetadataWithNotify(x, y, z, next.ordinal(), 3)) return false;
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
            computer.saveOCDevices();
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
        if (device instanceof ComputerTile computer && !Content.fitsPacket(item)) {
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
                if ("network_connector".equals(kind)) NetworkDevices.broken(device);
                // Removable media travel separately, even on a forced or creative removal.
                if (device.getSizeInventory() > 0) {
                    ItemStack medium = device.decrStackSize(0, 1);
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
