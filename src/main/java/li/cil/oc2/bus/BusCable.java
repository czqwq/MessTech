/* SPDX-License-Identifier: MIT */
package li.cil.oc2.bus;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemDye;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.Content;
import li.cil.oc2.block.DeviceBlock;
import li.cil.oc2.block.DeviceTile;

/**
 * OC2's cable, six independent plugs, and facade occupy one block. The ordinary ItemBlock creates
 * a core by default. A plug placed on a device can create the same block without a core.
 */
public final class BusCable {

    private static final String CABLE = "bus_cable";
    private static final String INTERFACE = "bus_interface";
    private static final String NO_CORE = "busNoCore";
    private static final String INTERFACES = "busInterfaces";
    private static final String CONNECTIONS = "busConnections";
    private static final String TINT = "busTint";
    private static final String FACADE = "busFacade";
    private static final String NAME = "busName";
    private static final String PORT = "busPort";
    private static final int ALL_SIDES = 0x3F;

    private BusCable() {}

    public static void initialize() {
        BusLabel.initialize();
    }

    public static int interfaces(DeviceTile tile) {
        return tile.data()
            .getByte(INTERFACES) & ALL_SIDES;
    }

    public static boolean hasCable(DeviceTile tile) {
        return !tile.data()
            .getBoolean(NO_CORE);
    }

    public static int color(DeviceTile tile) {
        NBTTagCompound data = tile.data();
        return data.hasKey(TINT) ? data.getInteger(TINT) & 0xFFFFFF : 0xFFFFFF;
    }

    public static String name(DeviceTile tile, ForgeDirection side) {
        if ((interfaces(tile) & side.flag) == 0) return "";
        String text = tile.data()
            .getString(NAME + side.ordinal());
        return BusLabel.valid(text) ? text : "";
    }

    static void rename(DeviceTile tile, ForgeDirection side, String text) {
        if ((interfaces(tile) & side.flag) == 0 || !BusLabel.valid(text)) return;
        text = text.trim();
        if (text.equals(name(tile, side))) return;
        if (text.isEmpty()) tile.data()
            .removeTag(NAME + side.ordinal());
        else tile.data()
            .setString(NAME + side.ordinal(), text);
        tile.busChanged();
        tile.sync();
    }

    static UUID portId(DeviceTile tile, ForgeDirection side) {
        String key = PORT + side.ordinal();
        NBTTagCompound data = tile.data();
        if (data.hasKey(key + "Most", 4) && data.hasKey(key + "Least", 4)) {
            return new UUID(data.getLong(key + "Most"), data.getLong(key + "Least"));
        }
        return UUID.nameUUIDFromBytes((tile.deviceId() + "/" + key).getBytes(StandardCharsets.UTF_8));
    }

    public static ItemStack facade(DeviceTile tile) {
        if (!hasFacade(tile)) return null;
        ItemStack cover = ItemStack.loadItemStackFromNBT(
            tile.data()
                .getCompoundTag(FACADE));
        if (cover != null) cover.stackSize = 1;
        return cover;
    }

    /** Use the actual hit, including its position along an arm, not just the normal of its box. */
    public static ItemStack pick(DeviceTile tile, MovingObjectPosition target) {
        ItemStack cover = facade(tile);
        if (cover != null) return cover;
        if (!hasCable(tile) && interfaces(tile) != 0) return Content.stack(INTERFACE);
        if (target != null && target.hitVec != null) {
            Vec3 pos = target.hitVec;
            ForgeDirection side = hit(
                ForgeDirection.getOrientation(target.sideHit),
                pos.xCoord - tile.xCoord,
                pos.yCoord - tile.yCoord,
                pos.zCoord - tile.zCoord);
            if ((interfaces(tile) & side.flag) != 0) return Content.stack(INTERFACE);
        }
        return Content.stack(CABLE);
    }

    static boolean hasFacade(DeviceTile tile) {
        return tile.data()
            .hasKey(FACADE, 10);
    }

    public static int connections(IBlockAccess world, DeviceTile tile) {
        if (!hasCable(tile)) return 0;
        int plugs = interfaces(tile);
        int result = 0;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if ((plugs & side.flag) != 0) continue;
            if (!(world instanceof World) && tile.getWorldObj() != null
                && tile.yCoord + side.offsetY >= tile.getWorldObj()
                    .getHeight())
                continue;
            DeviceTile neighbor = at(
                world,
                tile.xCoord + side.offsetX,
                tile.yCoord + side.offsetY,
                tile.zCoord + side.offsetZ);
            if (acceptsWire(neighbor, side.getOpposite())) result |= side.flag;
        }
        return result;
    }

    static int savedConnections(DeviceTile tile) {
        return tile.data()
            .getByte(CONNECTIONS) & ALL_SIDES;
    }

    static void saveConnections(DeviceTile tile, int mask) {
        if (savedConnections(tile) == mask) return;
        tile.data()
            .setByte(CONNECTIONS, (byte) mask);
        tile.markDirty();
    }

    static boolean acceptsWire(DeviceTile tile, ForgeDirection side) {
        return tile != null && hasCable(tile) && (interfaces(tile) & side.flag) == 0;
    }

    static DeviceTile at(IBlockAccess world, int x, int y, int z) {
        // Only real worlds need a no-load check. A render cache returns air beyond the world bounds.
        if (world instanceof World level ? !level.blockExists(x, y, z) : y < 0) return null;
        if (world.getBlock(x, y, z) != Content.block(CABLE)) return null;
        TileEntity te = world.getTileEntity(x, y, z);
        return te instanceof DeviceTile tile && !tile.isInvalid() ? tile : null;
    }

    /** Called from the interface item's onItemUse, so Forge can cancel or roll back a new placement. */
    public static boolean useInterface(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        if (side < 0 || side >= 6 || stack == null || stack.stackSize <= 0 || !world.blockExists(x, y, z)) {
            return false;
        }
        ForgeDirection face = ForgeDirection.getOrientation(side);
        DeviceTile clicked = at(world, x, y, z);
        if (clicked != null && insert(clicked, player, stack, hit(face, hitX, hitY, hitZ))) return true;
        if (!world.getBlock(x, y, z)
            .isReplaceable(world, x, y, z)) {
            x += face.offsetX;
            y += face.offsetY;
            z += face.offsetZ;
        }
        if (!world.blockExists(x, y, z)) return false;
        DeviceTile existing = at(world, x, y, z);
        if (existing != null) return insert(existing, player, stack, face.getOpposite());
        Block cable = Content.block(CABLE);
        if (!mayPlace(world, player, x, y, z, side, stack)
            || !world.canPlaceEntityOnSide(cable, x, y, z, false, side, player, stack)) return false;
        if (!world.isRemote) {
            int meta = cable.onBlockPlaced(world, x, y, z, side, hitX, hitY, hitZ, 0);
            ItemBlock item = (ItemBlock) Content.item(CABLE);
            if (!item.placeBlockAt(stack, player, world, x, y, z, side, hitX, hitY, hitZ, meta)) return false;
            DeviceTile placed = at(world, x, y, z);
            if (placed == null) {
                if (world.getBlock(x, y, z) == cable) world.setBlockToAir(x, y, z);
                return false;
            }
            placed.data()
                .setBoolean(NO_CORE, true);
            install(placed, face.getOpposite());
            // ForgeHooks restores this same stack object if a PlaceEvent listener cancels.
            if (!player.capabilities.isCreativeMode) stack.stackSize--;
        }
        return true;
    }

    public static boolean canAddCore(World world, int x, int y, int z) {
        DeviceTile tile = at(world, x, y, z);
        return tile != null && !hasCable(tile);
    }

    /** Called by the cable ItemBlock before falling back to ordinary adjacent block placement. */
    public static boolean addCore(ItemStack stack, EntityPlayer player, World world, int x, int y, int z) {
        DeviceTile tile = at(world, x, y, z);
        if (tile == null || hasCable(tile) || stack == null || stack.stackSize <= 0) return false;
        if (editable(tile, player, ForgeDirection.UP, stack) && !world.isRemote) {
            tile.data()
                .removeTag(NO_CORE);
            consume(player, stack);
            changed(tile, true);
        }
        return true;
    }

    public static boolean activate(DeviceTile tile, EntityPlayer player, int side, float hitX, float hitY, float hitZ) {
        ItemStack stack = player.getCurrentEquippedItem();
        if (stack == null || stack.stackSize <= 0 || side < 0 || side >= 6) return false;
        String item = Content.id(stack);
        ForgeDirection face = hit(ForgeDirection.getOrientation(side), hitX, hitY, hitZ);
        World world = tile.getWorldObj();
        if (CABLE.equals(item)) return addCore(stack, player, world, tile.xCoord, tile.yCoord, tile.zCoord);
        if (INTERFACE.equals(item)) return insert(tile, player, stack, face);
        if (Content.isWrench(stack)) {
            if (!editable(tile, player, face, stack)) return true;
            if (player.isSneaking()) return remove(tile, player, face);
            if ((interfaces(tile) & face.flag) != 0) BusLabel.open(tile, player, face);
            return true;
        }
        if (player.isSneaking() || tile.data()
            .hasKey(FACADE)) return false;
        if (stack.getItem() == Items.dye) {
            int dye = stack.getItemDamage();
            if (dye < 0 || dye >= ItemDye.field_150922_c.length) return false;
            int tint = dye == 15 ? 0xFFFFFF : ItemDye.field_150922_c[dye];
            // The color is cosmetic. Dye never changes the graph or device IDs.
            if (color(tile) != tint && editable(tile, player, face, stack) && !world.isRemote) {
                tile.data()
                    .setInteger(TINT, tint);
                consume(player, stack);
                tile.sync();
            }
            return true;
        }
        if (interfaces(tile) != 0 || !(stack.getItem() instanceof ItemBlock)) return false;
        if (!validFacade(stack)) {
            // Claim the interaction just as upstream does. Otherwise Forge places the rejected
            // cover in the neighboring cell, possibly obstructing another interface.
            if (!world.isRemote)
                player.addChatMessage(new ChatComponentTranslation("message.oc2.invalid_facade_block"));
            return true;
        }
        if (editable(tile, player, face, stack) && !world.isRemote) {
            ItemStack cover = stack.copy();
            cover.stackSize = 1;
            tile.data()
                .setTag(FACADE, cover.writeToNBT(new NBTTagCompound()));
            consume(player, stack);
            tile.sync();
        }
        return true;
    }

    public static ArrayList<ItemStack> drops(DeviceTile tile) {
        ArrayList<ItemStack> items = new ArrayList<>();
        if (hasCable(tile)) items.add(Content.stack(CABLE));
        int count = Integer.bitCount(interfaces(tile));
        if (count > 0) items.add(Content.stack(INTERFACE, count));
        ItemStack cover = facade(tile);
        if (cover != null) items.add(cover);
        return items;
    }

    static boolean editable(DeviceTile tile, EntityPlayer player, ForgeDirection face, ItemStack stack) {
        World world = tile.getWorldObj();
        return player.worldObj == world && !tile.isInvalid()
            && player.getDistanceSq(tile.xCoord + 0.5, tile.yCoord + 0.5, tile.zCoord + 0.5) <= 64
            && mayPlace(world, player, tile.xCoord, tile.yCoord, tile.zCoord, face.ordinal(), stack)
            && (world.isRemote || tile.canUse(player));
    }

    private static boolean mayPlace(World world, EntityPlayer player, int x, int y, int z, int side, ItemStack stack) {
        return world.blockExists(x, y, z) && player.canPlayerEdit(x, y, z, side, stack)
            && (world.isRemote || world.canMineBlock(player, x, y, z));
    }

    private static boolean insert(DeviceTile tile, EntityPlayer player, ItemStack stack, ForgeDirection face) {
        if (tile.data()
            .hasKey(FACADE) || ((interfaces(tile) | connections(tile.getWorldObj(), tile)) & face.flag) != 0) {
            return false;
        }
        if (editable(tile, player, face, stack) && !tile.getWorldObj().isRemote) {
            install(tile, face);
            consume(player, stack);
        }
        return true;
    }

    private static void install(DeviceTile tile, ForgeDirection face) {
        NBTTagCompound data = tile.data();
        data.setByte(INTERFACES, (byte) (interfaces(tile) | face.flag));
        data.removeTag(NAME + face.ordinal());
        assignId(tile, face);
        changed(tile, true);
    }

    static void assignId(DeviceTile tile, ForgeDirection face) {
        NBTTagCompound data = tile.data();
        String key = PORT + face.ordinal();
        UUID id = UUID.randomUUID();
        data.setLong(key + "Most", id.getMostSignificantBits());
        data.setLong(key + "Least", id.getLeastSignificantBits());
    }

    private static void consume(EntityPlayer player, ItemStack stack) {
        if (player.capabilities.isCreativeMode) return;
        if (--stack.stackSize == 0 && player.getCurrentEquippedItem() == stack) {
            player.inventory.setInventorySlotContents(player.inventory.currentItem, null);
        }
        player.inventory.markDirty();
    }

    private static boolean remove(DeviceTile tile, EntityPlayer player, ForgeDirection face) {
        World world = tile.getWorldObj();
        NBTTagCompound data = tile.data();
        if (data.hasKey(FACADE)) {
            if (!world.isRemote) {
                ItemStack cover = facade(tile);
                data.removeTag(FACADE);
                tile.sync();
                giveBack(player, cover);
            }
            return true;
        }
        int plugs = interfaces(tile);
        // The block's normal wrench handler takes care of the last remaining part.
        if (Integer.bitCount(plugs) + (hasCable(tile) ? 1 : 0) <= 1) return false;
        if (world.isRemote) return true;
        if ((plugs & face.flag) != 0) {
            data.setByte(INTERFACES, (byte) (plugs & ~face.flag));
            data.removeTag(NAME + face.ordinal());
            data.removeTag(PORT + face.ordinal() + "Most");
            data.removeTag(PORT + face.ordinal() + "Least");
            changed(tile, false);
            giveBack(player, Content.stack(INTERFACE));
        } else if (hasCable(tile)) {
            data.setBoolean(NO_CORE, true);
            data.removeTag(CONNECTIONS);
            changed(tile, false);
            giveBack(player, Content.stack(CABLE));
        }
        return true;
    }

    private static void giveBack(EntityPlayer player, ItemStack stack) {
        if (stack == null || player.capabilities.isCreativeMode
            || !player.worldObj.getGameRules()
                .getGameRuleBooleanValue("doTileDrops"))
            return;
        if (!player.inventory.addItemStackToInventory(stack) && stack.stackSize > 0) {
            player.worldObj
                .spawnEntityInWorld(new EntityItem(player.worldObj, player.posX, player.posY, player.posZ, stack));
        }
    }

    private static boolean validFacade(ItemStack stack) {
        if (!(stack.getItem() instanceof ItemBlock item) || stack.hasTagCompound()) return false;
        Block block = Block.getBlockFromItem(item);
        return block != null && block.isOpaqueCube()
            && block.renderAsNormalBlock()
            && block.getRenderType() == 0
            && !block.hasTileEntity(item.getMetadata(stack.getItemDamage()));
    }

    private static void changed(DeviceTile tile, boolean installed) {
        tile.sync();
        tile.busChanged();
        World world = tile.getWorldObj();
        Block.SoundType sound = Content.block(CABLE).stepSound;
        world.playSoundEffect(
            tile.xCoord + 0.5,
            tile.yCoord + 0.5,
            tile.zCoord + 0.5,
            installed ? sound.func_150496_b() : sound.getBreakSound(),
            (sound.getVolume() + 1) / 2,
            sound.getPitch() * 0.8F);
        for (ForgeDirection face : ForgeDirection.VALID_DIRECTIONS) {
            int x = tile.xCoord + face.offsetX, y = tile.yCoord + face.offsetY, z = tile.zCoord + face.offsetZ;
            if (!world.blockExists(x, y, z) || !(world.getBlock(x, y, z) instanceof DeviceBlock)) continue;
            if (world.getTileEntity(x, y, z) instanceof DeviceTile neighbor && !neighbor.isInvalid()) {
                neighbor.busChanged();
            }
        }
    }

    /** Select a cable part from block-local coordinates, using the surface normal only to break ties. */
    public static ForgeDirection hit(ForgeDirection fallback, double x, double y, double z) {
        ForgeDirection result = fallback;
        double distance = 0;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            double value = (x - 0.5) * side.offsetX + (y - 0.5) * side.offsetY + (z - 0.5) * side.offsetZ;
            if (value > distance || value == distance && side == fallback) {
                distance = value;
                result = side;
            }
        }
        return result;
    }
}
