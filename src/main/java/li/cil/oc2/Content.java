/* SPDX-License-Identifier: MIT */

package li.cil.oc2;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTSizeTracker;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.oredict.OreDictionary;

import cpw.mods.fml.common.registry.GameRegistry;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.api.API;
import li.cil.oc2.block.ComputerTile;
import li.cil.oc2.block.DeviceBlock;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.energy.RobotBatteryItem;
import li.cil.oc2.integration.computronics.ComputronicsCards;
import li.cil.oc2.integration.oc.NativeUpgrades;
import li.cil.oc2.item.DeviceBlockItem;
import li.cil.oc2.item.HardwareItem;
import li.cil.oc2.media.MediaImages;

public final class Content {

    private static final String[] BLOCK_IDS = { "bus_cable", "charger", "computer", "creative_energy", "disk_drive",
        "flash_drive", "keyboard", "network_connector", "network_hub", "internet_gateway", "projector",
        "redstone_interface", "terminal", "transposer" };
    private static final String[] ITEM_IDS = { "bus_interface", "wrench", "manual", "robot", "network_cable",
        "cpu_riscv", "cpu_z80", "cpu_creative", "memory_small", "memory_medium", "memory_large", "hard_drive_small",
        "hard_drive_medium", "hard_drive_large", "flash_memory", "floppy", "file_import_export_card",
        "network_interface_card", "network_tunnel_card", "redstone_interface_card", "serial_interface_card",
        "sound_card", "block_operations_module", "crafting_module", "inventory_operations_module",
        "network_tunnel_module", "scanner_module", "tank_operations_module", "circuit_board", "transistor" };
    private static final Map<String, Block> BLOCKS = new LinkedHashMap<>();
    private static final Map<String, Item> ITEMS = new LinkedHashMap<>();
    private static final Set<String> TOOLS = Set.of("wrench", "cpu_riscv", "cpu_z80");

    public static final CreativeTabs TAB = new CreativeTabs("oc2") {

        @Override
        @SideOnly(Side.CLIENT)
        public Item getTabIconItem() {
            return item("computer");
        }
    };

    private Content() {}

    static void register() {
        for (String id : BLOCK_IDS) {
            Block block = new DeviceBlock(id);
            GameRegistry.registerBlock(block, DeviceBlockItem.class, id);
            BLOCKS.put(id, block);
            ITEMS.put(id, Item.getItemFromBlock(block));
        }
        for (String id : ITEM_IDS) {
            Item item = "robot".equals(id) ? new RobotBatteryItem() : new HardwareItem(id);
            GameRegistry.registerItem(item, id);
            ITEMS.put(id, item);
        }
        GameRegistry.registerTileEntity(DeviceTile.class, "oc2:device");
        GameRegistry.registerTileEntity(ComputerTile.class, "oc2:computer");
    }

    public static String id(Block block) {
        return block instanceof DeviceBlock device ? device.kind() : "";
    }

    public static String id(ItemStack stack) {
        if (stack == null) return "";
        Item item = stack.getItem();
        if (item instanceof HardwareItem hardware) return hardware.kind();
        if (item instanceof DeviceBlockItem device) return device.kind();
        return "";
    }

    public static Block block(String id) {
        return BLOCKS.get(id);
    }

    public static Item item(String id) {
        return ITEMS.get(id);
    }

    public static ItemStack stack(String id) {
        return stack(id, 1);
    }

    public static ItemStack stack(String id, int count) {
        Item item = ITEMS.get(id);
        if (item == null) throw new IllegalArgumentException("Unregistered OC2 item " + id);
        return new ItemStack(item, count);
    }

    public static ItemStack imaged(String id, String image) {
        ItemStack stack = stack(id);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("oc2Image", image);
        stack.setTagCompound(tag);
        return stack;
    }

    public static String image(ItemStack stack) {
        return stack != null && stack.hasTagCompound() ? stack.getTagCompound()
            .getString("oc2Image") : "";
    }

    public static boolean media(String id) {
        return id.equals("flash_memory") || id.equals("floppy") || id.startsWith("hard_drive_");
    }

    /** A custom RAM size affects both the server's allocation and the client's display. */
    public static int memoryCapacity(ItemStack stack, int fallback) {
        if (stack == null || !stack.hasTagCompound()) return fallback;
        return memoryCapacity(stack.getTagCompound(), fallback);
    }

    static int memoryCapacity(NBTTagCompound tag, int fallback) {
        int size = 0;
        if (tag.hasKey("oc2Capacity", 3)) {
            size = tag.getInteger("oc2Capacity");
        } else if (tag.hasKey("oc2", 10)) {
            NBTTagCompound oc2 = tag.getCompoundTag("oc2");
            if (oc2.hasKey("capacity", 3)) size = oc2.getInteger("capacity");
        }
        return size >= 4096 && size <= Config.MAX_MEMORY_BANK_SIZE && (size & 3) == 0 ? size : fallback;
    }

    public static int capacity(ItemStack stack) {
        String kind = id(stack);
        int size = switch (kind) {
            case "memory_small" -> Config.memorySmallSize;
            case "memory_medium" -> Config.memoryMediumSize;
            case "memory_large" -> Config.memoryLargeSize;
            case "hard_drive_small" -> Config.hardDriveSmallSize;
            case "hard_drive_medium" -> Config.hardDriveMediumSize;
            case "hard_drive_large" -> Config.hardDriveLargeSize;
            case "flash_memory" -> 8192;
            case "floppy" -> Config.floppySize;
            default -> 0;
        };
        if (kind.startsWith("memory_")) return memoryCapacity(stack, size);
        if (media(kind) && stack.hasTagCompound()) {
            int stored = stack.getTagCompound()
                .getInteger("oc2Capacity");
            // A smaller new server quota must never silently shrink an already formatted disk.
            if (stored > 0 && stored <= Config.MEDIA_SIZE_LIMIT) return stored;
            MediaImages.Descriptor resource = MediaImages.describeLocal(image(stack));
            if (resource != null) size = Math.max(size, resource.size);
        }
        return size;
    }

    public static boolean craftingTool(String id) {
        return TOOLS.contains(id);
    }

    public static boolean isWrench(ItemStack stack) {
        if (stack == null) return false;
        if ("wrench".equals(id(stack))) return true;
        for (int ore : OreDictionary.getOreIDs(stack)) {
            String name = OreDictionary.getOreName(ore);
            if ("craftingToolWrench".equals(name) || "toolWrench".equals(name) || "oc:wrench".equals(name)) return true;
        }
        return false;
    }

    public static boolean accepts(boolean robot, int slot, ItemStack stack) {
        if (stack == null || slot < 0 || slot >= (robot ? 12 : 14)) return false;
        String id = id(stack);
        if (slot == 0) return id.startsWith("cpu_");
        if (slot <= 4) return id.startsWith("memory_");
        if (slot <= (robot ? 5 : 8)) return id.startsWith("hard_drive_");
        if (robot && slot == 6) return id.equals("floppy");
        if (slot == (robot ? 7 : 9)) return id.equals("flash_memory");
        return (robot ? id.endsWith("_module") || ComputronicsCards.acceptsUpgrade(stack)
            : id.endsWith("_card") || ComputronicsCards.accepts(stack)) || NativeUpgrades.accepts(stack)
            || API.accepts(robot, stack);
    }

    public static boolean validHardwareEntry(NBTTagCompound entry) {
        return entry.hasKey("Slot", 1) && entry.hasKey("id", 2)
            && entry.hasKey("Count", 1)
            && entry.getByte("Count") == 1
            && entry.hasKey("Damage", 2)
            && (!entry.hasKey("tag") || entry.hasKey("tag", 10));
    }

    /** A mod may reject an old or malformed item tag while loading it. Never propagate that to a tooltip. */
    public static ItemStack readHardwareItem(NBTTagCompound entry) {
        if (!validHardwareEntry(entry)) return null;
        try {
            // Vanilla shares the nested "tag" compound with the stack. A driver or item may
            // initialize it on read, including while displaying a creative inventory preview.
            ItemStack item = ItemStack.loadItemStackFromNBT((NBTTagCompound) entry.copy());
            return item != null && item.getItem() != null && item.stackSize == 1 ? item : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    @SideOnly(Side.CLIENT)
    public static String hardwareName(ItemStack stack) {
        try {
            return stack.getDisplayName();
        } catch (RuntimeException invalidItemData) {
            // A disabled or old upgrade may still be recoverable from a packed machine.
            return String.valueOf(Item.itemRegistry.getNameForObject(stack.getItem()));
        }
    }

    /** Legacy PacketBuffer uses a signed short for the compressed payload and a separate NBT allocation budget. */
    public static boolean fitsPacket(ItemStack stack) {
        if (stack == null || !stack.hasTagCompound()) return true;
        try {
            byte[] data = CompressedStreamTools.compress(stack.getTagCompound());
            if (data.length > Short.MAX_VALUE) return false;
            CompressedStreamTools.func_152457_a(data, new NBTSizeTracker(2097152L));
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
