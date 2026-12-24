package com.refinedmods.refinedstorage.legacy;

import java.util.ArrayList;

import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.refinedmods.refinedstorage.legacy.automation.RSAutomation;
import com.refinedmods.refinedstorage.legacy.automation.RSInterfaceNode;
import com.refinedmods.refinedstorage.legacy.craft.RSCrafting;
import com.refinedmods.refinedstorage.legacy.menu.RSMenu;
import com.refinedmods.refinedstorage.legacy.network.RSNetworks;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;
import com.refinedmods.refinedstorage.legacy.power.RSPoweredNode;
import com.refinedmods.refinedstorage.legacy.render.RSRender;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.storage.RSStorage;
import com.refinedmods.refinedstorage.legacy.wireless.RSWireless;
import com.refinedmods.refinedstorage.legacy.world.RSWorld;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public final class RSBlock extends BlockContainer {

    public final String id;

    RSBlock(String id) {
        super(Material.iron);
        this.id = id;
        setBlockName(RefinedStorage.MODID + "." + id);
        setCreativeTab(RefinedStorage.TAB);
        setHardness(2);
        setResistance(6);
        setStepSound(soundTypeMetal);
        setHarvestLevel("pickaxe", 0);
        // Block cached these values before the device id was available.
        opaque = isOpaqueCube();
        setLightOpacity(opaque ? 255 : 0);
    }

    @Override
    public boolean hasTileEntity(int meta) {
        return !"machine_casing".equals(id);
    }

    @Override
    public TileEntity createNewTileEntity(World world, int meta) {
        if (!hasTileEntity(meta)) return null;
        if (RSContent.isController(id) || RSContent.isPortable(id)) return new RSPoweredNode(id);
        if (id.equals("interface")) return new RSInterfaceNode(id);
        if (id.equals("storage_monitor")) return new RSMonitorNode();
        return new RSNode(id);
    }

    @Override
    public int onBlockPlaced(World world, int x, int y, int z, int side, float hx, float hy, float hz, int meta) {
        return hasTileEntity(meta) && side >= 0 && side < 6 ? side : 0;
    }

    @Override
    public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase placer, ItemStack stack) {
        RSNode node = RSNode.at(world, x, y, z);
        if (node == null) return;
        int side = world.getBlockMetadata(x, y, z);
        int turn = placer == null ? 0 : MathHelper.floor_double(placer.rotationYaw * 4 / 360 + .5) & 3;
        node.roll = turn;
        if (RSContent.isCableLike(id) || node.is("wireless_transmitter")
            || node.is("detector")
            || node.is("autocrafter")) {
            node.facing = ForgeDirection.getOrientation(side)
                .getOpposite()
                .ordinal();
        } else if (node.is("relay")
            || (placer != null && Math.abs(placer.rotationPitch) > 60 && !node.is("security_manager"))) {
                node.facing = side;
            } else {
                node.facing = new int[] { 2, 5, 3, 4 }[turn];
            }
        if (placer instanceof EntityPlayer player) {
            node.owner = player.getUniqueID();
            node.ownerName = player.getCommandSenderName();
        }
        if (stack != null && stack.hasTagCompound()
            && RSContent.colorable(id)
            && stack.getTagCompound()
                .hasKey("Color")) {
            node.color = stack.getTagCompound()
                .getByte("Color") & 15;
        }
        if (world.isRemote) return;
        if (stack != null) {
            RSEnergy.readDrop(node, stack);
            RSStorage.readDrop(node, stack);
            RSMenu.readPortable(node, stack);
            RSAutomation.readDrop(node, stack);
            if (node.is("constructor") || node.is("destructor")) RSWorld.readDrop(node, stack);
            if (stack.hasTagCompound()) {
                RSPackedContents.restore(node, stack);
                RSCrafting.readDrop(node, stack);
                if (stack.getTagCompound()
                    .hasKey("Settings", 10))
                    node.readConfig(
                        stack.getTagCompound()
                            .getCompoundTag("Settings"));
            }
            if (stack.hasDisplayName()) node.config.setString("name", stack.getDisplayName());
        }
        node.changed();
    }

    @Override
    public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player, int side, float hx, float hy,
        float hz) {
        RSNode node = RSNode.at(world, x, y, z);
        if (node == null) return false;
        ItemStack held = player.getHeldItem();
        if (RSWireless.bind(node, player, held) || RSStorage.upgrade(node, player, held)) return true;
        if (RSInteraction.use(node, player, held, side)) return true;
        if (node.is("cable")) return false;
        if (!world.isRemote && node.allows(player, RSAccess.Permission.OPEN)) {
            if (!node.is("storage_monitor") || side != node.facing || !RSAutomation.activate(node, player)) {
                RSMenu.open(player, node);
            }
        }
        return true;
    }

    @Override
    public void onBlockClicked(World world, int x, int y, int z, EntityPlayer player) {
        if (!world.isRemote && "storage_monitor".equals(id)) {
            RSNode node = RSNode.at(world, x, y, z);
            if (node != null && node.allows(player, RSAccess.Permission.EXTRACT)) RSAutomation.attack(node, player);
        }
    }

    @Override
    public void onNeighborBlockChange(World world, int x, int y, int z, Block neighbor) {
        if (!world.isRemote && hasTileEntity(0)) RSNetworks.changed(RSNode.at(world, x, y, z));
    }

    @Override
    public boolean canProvidePower() {
        return "detector".equals(id);
    }

    @Override
    public int isProvidingWeakPower(IBlockAccess world, int x, int y, int z, int side) {
        return canProvidePower() && world.getTileEntity(x, y, z) instanceof RSNode node && node.signal ? 15 : 0;
    }

    @Override
    public boolean removedByPlayer(World world, EntityPlayer player, int x, int y, int z, boolean harvest) {
        RSNode node = RSNode.at(world, x, y, z);
        if (node != null && !node.allows(player, RSAccess.Permission.BUILD)) return false;
        if (node != null) node.creativeBreak = player.capabilities.isCreativeMode;
        try {
            return super.removedByPlayer(world, player, x, y, z, harvest);
        } finally {
            if (node != null) node.creativeBreak = false;
        }
    }

    @Override
    public boolean canSilkHarvest(World world, EntityPlayer player, int x, int y, int z, int meta) {
        return false;
    }

    @Override
    public ArrayList<ItemStack> getDrops(World world, int x, int y, int z, int meta, int fortune) {
        // Vanilla harvest runs after the tile has gone. Dynamic drops are emitted exactly once in breakBlock.
        return hasTileEntity(meta) ? new ArrayList<>() : super.getDrops(world, x, y, z, meta, fortune);
    }

    private ItemStack visualStack(RSNode node) {
        ItemStack stack = new ItemStack(this);
        if (node != null && RSContent.colorable(id) && node.color != RSContent.defaultColor(id)) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setByte("Color", (byte) node.color);
            stack.setTagCompound(tag);
        }
        return stack;
    }

    @Override
    public ItemStack getPickBlock(MovingObjectPosition hit, World world, int x, int y, int z, EntityPlayer player) {
        return visualStack(RSNode.at(world, x, y, z));
    }

    @Override
    public void breakBlock(World world, int x, int y, int z, Block old, int meta) {
        if (!world.isRemote && hasTileEntity(meta)
            && !world.restoringBlockSnapshots
            && world.getTileEntity(x, y, z) instanceof RSNode node
            && node.is(id)) {
            if (node.is("security_manager")) RSAccess.broken(node);
            if (RSCrafting.host(node)) RSCrafting.broken(node);
            ItemStack stack = visualStack(node);
            RSCrafting.writeDrop(node, stack);
            RSStorage.writeDrop(node, stack);
            RSMenu.writePortable(node, stack);
            RSEnergy.writeDrop(node, stack);
            RSAutomation.writeDrop(node, stack);
            if (node.is("constructor") || node.is("destructor")) RSWorld.writeDrop(node, stack);
            if (node.hasCustomInventoryName()) stack.setStackDisplayName(node.getInventoryName());
            if (node.wrenched) RSInteraction.keepSettings(node, stack);
            node.disconnect();
            if (!RSContent.isPortable(id)) {
                int loose = node.wrenched ? RSPackedContents.pack(node, stack) : node.getSizeInventory();
                for (int i = 0; i < loose; i++) {
                    ItemStack contents = node.getStackInSlot(i);
                    if (contents != null && contents.stackSize > 0) dropBlockAsItem(world, x, y, z, contents);
                }
            }
            if (!RSWorld.deferDrop(node, stack, node.creativeBreak)
                && (!node.creativeBreak || stack.hasTagCompound())) {
                dropBlockAsItem(world, x, y, z, stack);
            }
        }
        super.breakBlock(world, x, y, z, old, meta);
    }

    @Override
    public int getMobilityFlag() {
        return hasTileEntity(0) ? 2 : 0;
    }

    @Override
    public boolean isOpaqueCube() {
        // Block's constructor calls this method before id has been assigned.
        return id != null && !RSContent.isCableLike(id)
            && !RSContent.isPortable(id)
            && !id.equals("wireless_transmitter")
            && !id.equals("detector");
    }

    @Override
    public boolean isSideSolid(IBlockAccess world, int x, int y, int z, ForgeDirection side) {
        return isOpaqueCube();
    }

    @Override
    public boolean renderAsNormalBlock() {
        return false;
    }

    @Override
    public void setBlockBoundsBasedOnState(IBlockAccess access, int x, int y, int z) {
        if (isOpaqueCube() || !(access.getTileEntity(x, y, z) instanceof RSNode node)) {
            setBlockBounds(0, 0, 0, 1, 1, 1);
            return;
        }
        if (RSContent.isPortable(id)) {
            ForgeDirection top = ForgeDirection.UP;
            if (node.direction().offsetY != 0) {
                top = switch (node.roll & 3) {
                    case 1 -> ForgeDirection.WEST;
                    case 2 -> ForgeDirection.NORTH;
                    case 3 -> ForgeDirection.EAST;
                    default -> ForgeDirection.SOUTH;
                };
                if (node.direction() == ForgeDirection.DOWN) top = top.getOpposite();
            }
            float[] box = { 0, 0, 0, 1, 1, 1 };
            box[end(top)] = positive(top) ? .825F : .175F;
            setBlockBounds(box[0], box[1], box[2], box[3], box[4], box[5]);
            return;
        }
        float low = node.is("detector") ? 0 : .375F;
        float high = 1 - low;
        float[] bounds = { low, low, low, high, high, high };
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (side == node.direction() && !node.is("cable")) {
                if (node.is("detector")) bounds[oppositeEnd(side)] = positive(side) ? .6875F : .3125F;
                else if (RSContent.isCableLike(id)) {
                    float edge = node.is("constructor") || node.is("destructor") ? .125F : .1875F;
                    for (int axis = 0; axis < 3; axis++) {
                        if (axis != end(side) % 3) {
                            bounds[axis] = Math.min(bounds[axis], edge);
                            bounds[axis + 3] = Math.max(bounds[axis + 3], 1 - edge);
                        }
                    }
                }
            } else {
                if (!RSContent.isCableLike(id)) continue;
                int nx = x + side.offsetX, ny = y + side.offsetY, nz = z + side.offsetZ;
                if (access instanceof World world && !world.blockExists(nx, ny, nz)) continue;
                if (!(access.getTileEntity(nx, ny, nz) instanceof RSNode other)
                    || !RSNetworks.connects(node, side, other)) continue;
            }
            bounds[end(side)] = positive(side) ? 1 : 0;
        }
        setBlockBounds(bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5]);
    }

    private static boolean positive(ForgeDirection side) {
        return side.offsetX + side.offsetY + side.offsetZ > 0;
    }

    private static int end(ForgeDirection side) {
        int axis = side.offsetX != 0 ? 0 : side.offsetY != 0 ? 1 : 2;
        return positive(side) ? axis + 3 : axis;
    }

    private static int oppositeEnd(ForgeDirection side) {
        return end(side.getOpposite());
    }

    @Override
    public net.minecraft.util.AxisAlignedBB getCollisionBoundingBoxFromPool(World world, int x, int y, int z) {
        setBlockBoundsBasedOnState(world, x, y, z);
        return super.getCollisionBoundingBoxFromPool(world, x, y, z);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public int getRenderType() {
        return RSRender.renderId();
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerBlockIcons(IIconRegister register) {
        blockIcon = RSRender.registerBlockIcons(register, id);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getIcon(int side, int meta) {
        return RSRender.blockIcon(id, side, meta);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getIcon(IBlockAccess access, int x, int y, int z, int side) {
        return RSRender.blockIcon(id, access, x, y, z, side);
    }
}
