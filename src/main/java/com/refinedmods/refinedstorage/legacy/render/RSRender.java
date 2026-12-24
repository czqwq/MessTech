package com.refinedmods.refinedstorage.legacy.render;

import static com.refinedmods.refinedstorage.legacy.render.RSMaterials.ERROR;
import static com.refinedmods.refinedstorage.legacy.render.RSMaterials.NEARLY_OFF;
import static com.refinedmods.refinedstorage.legacy.render.RSMaterials.NEARLY_ON;
import static com.refinedmods.refinedstorage.legacy.render.RSMaterials.OFF;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraftforge.client.IItemRenderer;
import net.minecraftforge.client.MinecraftForgeClient;
import net.minecraftforge.common.util.Constants.NBT;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.opengl.GL11;

import com.refinedmods.refinedstorage.api.storage.StateTrackedStorage;
import com.refinedmods.refinedstorage.api.storage.StorageState;
import com.refinedmods.refinedstorage.legacy.RSBlock;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSItem;
import com.refinedmods.refinedstorage.legacy.RSMonitorNode;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.craft.RSPattern;
import com.refinedmods.refinedstorage.legacy.network.RSNetworks;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.storage.RSStorage;
import com.refinedmods.refinedstorage.legacy.wireless.RSWireless;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import cpw.mods.fml.client.registry.RenderingRegistry;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Block models use the chunk tessellator. Only the changing contents of a storage monitor require a TESR. */
@SideOnly(Side.CLIENT)
public final class RSRender implements ISimpleBlockRenderingHandler, IItemRenderer {

    private static final int ID = RenderingRegistry.getNextAvailableRenderId();
    private static final Map<String, RSMaterials> BLOCKS = new ConcurrentHashMap<>();
    private static final Map<String, IIcon> ITEMS = new ConcurrentHashMap<>();
    private static final RSMesh CORE = new RSMesh("cable", "cable");
    private static final RSMesh EXTENSION = new RSMesh("extension", "cable");
    private static final RSMesh IMPORTER = new RSMesh("importer", "border");
    private static final RSMesh EXPORTER = new RSMesh("exporter", "border");
    private static final RSMesh EXTERNAL = new RSMesh("external_storage", "border");
    private static final RSMesh CONSTRUCTION = new RSMesh("constructor_destructor", "border", "front");
    private static final RSMesh TRANSMITTER = new RSMesh("wireless_transmitter", "torch");
    private static final RSMesh DETECTOR_ON = new RSMesh("detector_on", "side", "bottom", "top", "torch");
    private static final RSMesh DETECTOR_OFF = new RSMesh("detector_off", "side", "bottom", "top", "torch");
    private static final RSMesh PORTABLE = new RSMesh(
        "portable_grid",
        "texture0",
        "texture1",
        "texture2",
        "texture3",
        "texture4",
        "texture5",
        "texture6",
        "texture7");
    private static final RSMesh DISK = new RSMesh("disk", "base");
    private static final RSMesh LED = new RSMesh("led", "base");
    private static final RSMesh PORTABLE_DISK = new RSMesh("disk", true, "base");
    private static final RSMesh PORTABLE_LED = new RSMesh("led", true, "base");

    private RSRender() {}

    public static void initialize() {
        RSRender renderer = new RSRender();
        RenderingRegistry.registerBlockHandler(renderer);
        ClientRegistry.bindTileEntitySpecialRenderer(RSMonitorNode.class, new RSMonitorRenderer());
        for (RSBlock block : RSContent.blocks()) {
            if (RSContent.colorable(block.id) || RSContent.isPortable(block.id) || block.id.equals("disk_drive")) {
                MinecraftForgeClient.registerItemRenderer(Item.getItemFromBlock(block), renderer);
            }
        }
    }

    public static int renderId() {
        return ID;
    }

    @Override
    public int getRenderId() {
        return ID;
    }

    public static IIcon registerBlockIcons(IIconRegister register, String id) {
        RSMaterials materials = new RSMaterials(register, id);
        BLOCKS.put(id, materials);
        return materials.particle;
    }

    public static IIcon blockIcon(String id, int side, int meta) {
        RSMaterials materials = BLOCKS.get(id);
        return materials == null ? null : materials.icon(0, side, OFF);
    }

    public static IIcon blockIcon(String id, IBlockAccess world, int x, int y, int z, int side) {
        RSMaterials materials = BLOCKS.get(id);
        if (materials == null) return null;
        if (!(world.getTileEntity(x, y, z) instanceof RSNode node)) return materials.icon(0, side, OFF);
        return materials.icon(angle(id, node.direction(), node.roll), side, state(node));
    }

    public static IIcon registerItemIcons(IIconRegister register, String id) {
        if ("pattern".equals(id)) {
            sprite(register, "pattern_crafting");
            sprite(register, "pattern_processing");
        } else if (RSContent.isWireless(id) || id.equals("network_card")
            || id.equals("configuration_card")
            || id.equals("security_card")) {
                sprite(register, id + "_active");
            }
        return sprite(register, id);
    }

    private static IIcon sprite(IIconRegister register, String id) {
        IIcon icon = register
            .registerIcon(id.equals("debug_stick") ? "minecraft:stick" : RefinedStorage.MODID + ":" + id);
        ITEMS.put(id, icon);
        return icon;
    }

    public static IIcon itemIcon(String id, ItemStack stack) {
        if (stack == null || !stack.hasTagCompound()) return ITEMS.get(id);
        if (id.equals("pattern") && RSPattern.encoded(stack)) {
            return ITEMS.get(RSPattern.processing(stack) ? "pattern_processing" : "pattern_crafting");
        }
        boolean active = switch (id) {
            case "configuration_card" -> stack.getTagCompound()
                .hasKey("Config", 10);
            case "security_card" -> RSAccess.validCard(stack, false);
            case "network_card" -> RSWireless.bound(stack);
            default -> RSContent.isWireless(id) && RSWireless.bound(stack);
        };
        return ITEMS.get(active ? id + "_active" : id);
    }

    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z, Block block, int modelId,
        RenderBlocks renderer) {
        if (!(block instanceof RSBlock rs)) return false;
        RSMaterials materials = BLOCKS.get(rs.id);
        if (materials == null) return false;
        RSNode node = world.getTileEntity(x, y, z) instanceof RSNode tile ? tile : null;
        ForgeDirection facing = node == null ? defaultDirection(rs.id) : node.direction();
        draw(
            new RSMesh.Draw(world, x, y, z, renderer),
            rs.id,
            materials,
            node,
            facing,
            node == null ? RSContent.defaultColor(rs.id) : node.color & 15,
            node == null ? OFF : state(node),
            node == null ? 0 : node.diskStates);
        return true;
    }

    private static int state(RSNode node) {
        int color = node.color & 15;
        if (node.is("network_transmitter") && node.linkError) return ERROR;
        if (node.is("detector")) return node.signal ? color : OFF;
        if (RSContent.isPortable(node.id)) return (node.diskStates & 7) >= StorageState.NORMAL.ordinal() ? color : OFF;
        if (RSContent.isController(node.id)) {
            return switch (RSEnergy.level(node)) {
                case 3 -> color;
                case 2 -> NEARLY_ON;
                case 1 -> NEARLY_OFF;
                default -> OFF;
            };
        }
        return node.active ? color : OFF;
    }

    private static int angle(String id, ForgeDirection facing, int roll) {
        return switch (id) {
            case "wireless_transmitter", "detector" -> RSMesh.mounted(facing);
            case "autocrafter" -> RSMesh.autocrafter(facing);
            case "importer", "exporter", "external_storage", "constructor", "destructor", "relay", "security_manager", "grid", "crafting_grid", "pattern_grid", "disk_drive", "disk_interface", "storage_monitor", "portable_grid", "creative_portable_grid", "autocrafter_manager", "autocrafting_monitor" -> RSMesh
                .orientation(facing, roll);
            default -> 0;
        };
    }

    private static void draw(RSMesh.Draw draw, String id, RSMaterials materials, RSNode node, ForgeDirection facing,
        int color, int state, int disks) {
        int angle = angle(id, facing, node == null ? 0 : node.roll);
        if (materials.cable != null) {
            drawCable(draw, id, materials, node, facing, color, state, angle);
            return;
        }
        RSMesh mesh = switch (id) {
            case "wireless_transmitter" -> TRANSMITTER;
            case "detector" -> state == OFF ? DETECTOR_OFF : DETECTOR_ON;
            case "portable_grid", "creative_portable_grid" -> PORTABLE;
            default -> RSMesh.CUBE;
        };
        mesh.draw(draw, angle, materials.body, state);
        if (materials.disk != null && disks != 0 && !draw.hidden(RSMesh.diskSide(angle, RSContent.isPortable(id)))) {
            drawDisks(draw, materials, id, angle, disks);
        }
    }

    private static void drawCable(RSMesh.Draw draw, String id, RSMaterials materials, RSNode node,
        ForgeDirection facing, int color, int state, int angle) {
        CORE.draw(draw, 0, materials.cable, color);
        RSMesh attachment = switch (id) {
            case "importer" -> IMPORTER;
            case "exporter" -> EXPORTER;
            case "external_storage" -> EXTERNAL;
            case "constructor", "destructor" -> CONSTRUCTION;
            default -> null;
        };
        if (attachment != null) attachment.draw(draw, angle, materials.body, state);
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (attachment != null && side == facing) continue;
            if (draw.world == null) {
                if (side.offsetX == 0) continue;
            } else {
                int x = draw.x + side.offsetX;
                int y = draw.y + side.offsetY;
                int z = draw.z + side.offsetZ;
                if (node == null || !draw.available(x, y, z) || !(draw.world.getBlock(x, y, z) instanceof RSBlock))
                    continue;
                TileEntity neighbor = draw.world.getTileEntity(x, y, z);
                if (!(neighbor instanceof RSNode other) || !RSNetworks.connects(node, side, other)) continue;
            }
            EXTENSION.draw(draw, RSMesh.orientation(side, 0), materials.cable, color);
        }
    }

    private static void drawDisks(RSMesh.Draw draw, RSMaterials materials, String id, int angle, int disks) {
        boolean drive = id.equals("disk_drive");
        boolean portable = RSContent.isPortable(id);
        // DiskDriveRenderingProperties lays out pairs by row. DiskInterfaceRenderingProperties groups by column.
        int count = portable ? 1 : rackSlots(id);
        for (int slot = 0; slot < count; ++slot) {
            int packed = (disks >>> (slot * 4)) & 15;
            int led = packed & 7;
            if (led == 0 || led > StorageState.FULL.ordinal()) continue;
            int column = drive ? slot % 2 : slot / 3;
            int row = drive ? slot / 2 : slot % 3;
            int x = portable ? 0 : -2 - 7 * column;
            int y = portable ? 0 : (drive ? -2 : -6) - 3 * row;
            RSMaterials.Face[] surface = (packed & 8) == 0 ? materials.disk : materials.fluidDisk;
            (portable ? PORTABLE_DISK : DISK).draw(draw, angle, surface, OFF, x, y, 0);
            int state = led == StorageState.INACTIVE.ordinal() ? OFF : 0;
            (portable ? PORTABLE_LED : LED).draw(draw, angle, materials.led, state, x, y, led - 1);
        }
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    @Override
    public void renderInventoryBlock(Block block, int metadata, int modelId, RenderBlocks renderer) {
        if (block instanceof RSBlock rs) inventory(rs.id, null, false);
    }

    @Override
    public boolean handleRenderType(ItemStack stack, ItemRenderType type) {
        // ISBRH receives only metadata. Use the stack-aware path for dyed machines and retained disks.
        if (type == ItemRenderType.FIRST_PERSON_MAP || !stack.hasTagCompound()) return false;
        NBTTagCompound tag = stack.getTagCompound();
        return tag.hasKey("Color") || tag.hasKey("Disk")
            || (tag.hasKey("Contents", NBT.TAG_LIST) && rackSlots(RSContent.id(stack)) > 0);
    }

    @Override
    public boolean shouldUseRenderHelper(ItemRenderType type, ItemStack item, ItemRendererHelper helper) {
        return true;
    }

    @Override
    public void renderItem(ItemRenderType type, ItemStack item, Object... data) {
        inventory(
            RSContent.id(item),
            item,
            type == ItemRenderType.EQUIPPED || type == ItemRenderType.EQUIPPED_FIRST_PERSON);
    }

    private static ForgeDirection defaultDirection(String id) {
        return switch (id) {
            // Expose the different tapers in inventory. From the front the two large flat plates look identical.
            case "importer" -> ForgeDirection.NORTH;
            case "wireless_transmitter", "detector", "external_storage" -> ForgeDirection.DOWN;
            case "autocrafter" -> ForgeDirection.UP;
            default -> ForgeDirection.SOUTH;
        };
    }

    private static int rackSlots(String id) {
        return switch (id) {
            case "disk_drive" -> 8;
            case "disk_interface" -> 6;
            default -> 0;
        };
    }

    /** Like DiskDriveItemModel and DiskInterfaceItemModel, show the original slots with unpowered LEDs. */
    private static int retainedDisks(String id, ItemStack stack) {
        int slots = rackSlots(id);
        if (slots == 0 || stack == null || !stack.hasTagCompound()) return 0;
        NBTTagList contents = stack.getTagCompound()
            .getTagList("Contents", NBT.TAG_COMPOUND);
        int packed = 0;
        for (int i = 0; i < contents.tagCount(); i++) {
            NBTTagCompound entry = contents.getCompoundTagAt(i);
            int slot = entry.getByte("Slot");
            if (slot < 0 || slot >= slots || !entry.hasKey("Slot") || entry.getInteger("Size") != 1) continue;
            // Read only the registry name. Reconstructing the RSKey would copy its full NBT on every frame.
            String name = entry.getCompoundTag("Key")
                .getString("item");
            if (!(Item.itemRegistry.getObject(name) instanceof RSItem disk) || !RSContent.isDisk(disk.id)) continue;
            int light = StorageState.INACTIVE.ordinal() | (RSStorage.isFluid(disk.id) ? 8 : 0);
            packed |= light << (slot * 4);
        }
        return packed;
    }

    private static int portableDisk(ItemStack stack) {
        if (stack == null) return 0;
        ItemStack disk = RSContent.portableDisk(stack);
        if (disk == null) return 0;
        String id = RSContent.id(disk);
        if (!RSContent.isDisk(id)) return 0;
        long capacity = RSStorage.capacity(id);
        StorageState status = StorageState.INACTIVE;
        if (!RSEnergy.displayRequired() || RSEnergy.energy(stack) > 0) {
            status = capacity == Long.MAX_VALUE ? StorageState.NORMAL
                : StateTrackedStorage.computeState(capacity, RSStorage.stored(disk));
        }
        return status.ordinal() | (RSStorage.isFluid(id) ? 8 : 0);
    }

    private static void inventory(String id, ItemStack stack, boolean equipped) {
        RSMaterials materials = BLOCKS.get(id);
        if (materials == null) return;
        int color = stack != null && stack.hasTagCompound()
            && stack.getTagCompound()
                .hasKey("Color")
                    ? stack.getTagCompound()
                        .getByte("Color") & 15
                    : RSContent.defaultColor(id);
        int disks = RSContent.isPortable(id) ? portableDisk(stack) : retainedDisks(id, stack);
        int state = switch (id) {
            case "interface" -> OFF;
            case "portable_grid", "creative_portable_grid" -> (disks & 7) >= StorageState.NORMAL.ordinal() ? color
                : OFF;
            default -> color;
        };
        GL11.glPushMatrix();
        try {
            if (equipped) GL11.glTranslatef(.5F, .5F, .5F);
            GL11.glRotatef(90, 0, 1, 0);
            GL11.glTranslatef(-.5F, -.5F, -.5F);
            Tessellator t = Tessellator.instance;
            t.startDrawingQuads();
            draw(new RSMesh.Draw(null, 0, 0, 0, null), id, materials, null, defaultDirection(id), color, state, disks);
            t.draw();
        } finally {
            GL11.glPopMatrix();
        }
    }
}
