/* SPDX-License-Identifier: MIT */
package li.cil.oc2.recipe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraftforge.oredict.OreDictionary;
import net.minecraftforge.oredict.RecipeSorter;
import net.minecraftforge.oredict.ShapedOreRecipe;
import net.minecraftforge.oredict.ShapelessOreRecipe;

import cpw.mods.fml.common.registry.GameRegistry;
import li.cil.oc2.Content;
import li.cil.oc2.media.MediaImages;

/** OC2's crafting table recipes, using Forge ore names in place of common item tags. */
public final class Recipes {

    private static final String IRON = "ingotIron";
    private static final String COPPER = "ingotCopper";
    private static final String REDSTONE = "dustRedstone";
    private static final String DIAMOND = "gemDiamond";
    private static final String QUARTZ = "gemQuartz";
    private static final String GLASS = "blockGlass";
    private static final String BUTTON = "craftingButtonOC2";
    private static final List<MediaRecipe> MEDIA = new ArrayList<>();
    private static final List<IRecipe> VARIANTS = new ArrayList<>();

    private static volatile boolean clientLinuxAvailable;

    private Recipes() {}

    public static void register() {
        OreDictionary.registerOre(BUTTON, Blocks.stone_button);
        OreDictionary.registerOre(BUTTON, Blocks.wooden_button);
        final Object chest = OreDictionary.getOres("craftingChest")
            .isEmpty() ? Blocks.chest : "craftingChest";
        final Item transistor = Content.item("transistor");
        final Item board = Content.item("circuit_board");
        final Item bus = Content.item("bus_interface");
        final Item cable = Content.item("network_cable");

        shaped("transistor", 12, "RCR", "III", 'R', REDSTONE, 'C', Items.comparator, 'I', IRON);
        mix("circuit_board", 6, COPPER, Items.clay_ball, transistor);
        shaped("bus_cable", 16, "III", "CTC", "III", 'I', IRON, 'C', COPPER, 'T', transistor);
        mix("bus_interface", 1, transistor, Content.item("bus_cable"));
        shaped("wrench", 1, "I I", " T ", " I ", 'I', IRON, 'T', transistor);
        mix("manual", 1, Content.item("wrench"), Items.book);

        shaped("network_cable", 8, "SSS", "GTG", "SSS", 'S', Items.string, 'G', GLASS, 'T', transistor);
        shaped("network_connector", 4, " G ", "ITI", 'G', GLASS, 'I', IRON, 'T', transistor);
        final Item connector = Content.item("network_connector");
        machine("network_hub", connector, connector, board);
        machine("internet_gateway", connector, Items.ender_pearl, board);
        machine("computer", chest, bus, board);
        machine("robot", chest, Blocks.piston, board);
        machine("transposer", Blocks.hopper, bus, board);
        machine("redstone_interface", Items.comparator, bus, board);
        final ItemStack trapdoor = GameRegistry.findItemStack("etfuturum", "copper_trapdoor", 1);
        machine("charger", trapdoor == null ? Blocks.trapdoor : trapdoor, bus, "blockRedstone");
        peripheral("disk_drive", BUTTON, bus, Blocks.dispenser);
        peripheral("flash_drive", BUTTON, bus, Blocks.dropper);
        peripheral("projector", Blocks.redstone_lamp, bus, DIAMOND);
        peripheral("terminal", BUTTON, cable, Blocks.glass_pane);
        shaped("keyboard", 1, "UUU", "XTU", "IBI", 'U', BUTTON, 'X', bus, 'T', transistor, 'I', IRON, 'B', board);

        shaped("cpu_riscv", 1, "TQT", "RDR", "TQT", 'T', transistor, 'Q', QUARTZ, 'R', REDSTONE, 'D', DIAMOND);
        shaped("cpu_z80", 1, "TRT", "RCR", "TRT", 'T', transistor, 'R', REDSTONE, 'C', COPPER);
        memory("memory_small", COPPER);
        memory("memory_medium", "ingotGold");
        memory("memory_large", DIAMOND);
        storage("hard_drive_small", IRON, "gemLapis");
        storage("hard_drive_medium", IRON, QUARTZ);
        storage("hard_drive_large", IRON, DIAMOND);
        storage("flash_memory", COPPER, REDSTONE);
        storage("floppy", QUARTZ, REDSTONE);

        card("file_import_export_card", Items.paper);
        card("network_interface_card", GLASS);
        card("network_tunnel_card", Items.ender_pearl);
        card("redstone_interface_card", Blocks.redstone_torch);
        card("serial_interface_card", cable);
        card("sound_card", Blocks.noteblock);
        module("block_operations_module", new ItemStack(Items.diamond_pickaxe, 1, OreDictionary.WILDCARD_VALUE));
        module("crafting_module", Blocks.crafting_table);
        module("inventory_operations_module", chest);
        module("network_tunnel_module", Items.ender_pearl);
        module("scanner_module", Items.ender_eye);
        module("tank_operations_module", Items.bucket);

        RecipeSorter
            .register("oc2:media", MediaRecipe.class, RecipeSorter.Category.SHAPELESS, "after:forge:shapelessore");
        media("flash_memory", "cpu_riscv", "flash/riscv");
        media("flash_memory", "cpu_z80", "flash/z80");
        media("floppy", "cpu_z80", "floppy/cpm");
        media("hard_drive_small", "cpu_riscv", "hdd/openos2");
        media("hard_drive_large", "cpu_riscv", "hdd/sedna");
        for (String id : new String[] { "flash_memory", "floppy", "hard_drive_small", "hard_drive_medium",
            "hard_drive_large" }) {
            media(id, "wrench", "");
        }
    }

    public static void setClientLinuxAvailable(boolean available) {
        clientLinuxAvailable = available;
    }

    public static boolean clientLinuxAvailable() {
        // The settings packet can precede the media catalog, or still refer to the previous catalog.
        return clientLinuxAvailable && MediaImages.available("hdd/sedna");
    }

    /** A bootable example needs both the firmware and its system disk (external for CP/M). */
    public static boolean clientComputerAvailable(boolean z80, boolean linux) {
        if (z80) return MediaImages.available("flash/z80") && MediaImages.available("floppy/cpm");
        return MediaImages.available("flash/riscv")
            && (linux ? clientLinuxAvailable() : MediaImages.available("hdd/openos2"));
    }

    /** A catalog reload can enable an empty result or invalidate a cached disk without any slot changing. */
    public static boolean staleMediaResult(InventoryCrafting matrix, ItemStack result) {
        for (MediaRecipe recipe : MEDIA) {
            if (recipe.staleResult(matrix, result)) return true;
        }
        return false;
    }

    /** Real registered recipes requiring NBT-sensitive previews or retained-tool hints. */
    public static List<IRecipe> variantRecipes() {
        return Collections.unmodifiableList(VARIANTS);
    }

    /** Called at craft commit only. A preview or the acknowledgement of a stale disk never releases a blob. */
    public static ItemStack replacedMedium(IInventory matrix, ItemStack result) {
        if (matrix == null || result == null) return null;
        for (MediaRecipe recipe : MEDIA) {
            ItemStack old = recipe.replacedMedium(matrix, result);
            if (old != null) return old;
        }
        return null;
    }

    private static void shaped(String id, int count, Object... recipe) {
        ShapedOreRecipe shaped = new ShapedOreRecipe(Content.stack(id, count), recipe);
        GameRegistry.addRecipe(shaped);
        if (Content.media(id) || "computer".equals(id) || "robot".equals(id)) VARIANTS.add(shaped);
    }

    private static void mix(String id, int count, Object... recipe) {
        ShapelessOreRecipe shapeless = new ShapelessOreRecipe(Content.stack(id, count), recipe);
        GameRegistry.addRecipe(shapeless);
        if ("manual".equals(id)) VARIANTS.add(shapeless);
    }

    private static void machine(String id, Object top, Object sides, Object bottom) {
        shaped(
            id,
            1,
            "IAI",
            "XTX",
            "IBI",
            'I',
            IRON,
            'A',
            top,
            'X',
            sides,
            'T',
            Content.item("transistor"),
            'B',
            bottom);
    }

    private static void peripheral(String id, Object top, Object left, Object right) {
        shaped(
            id,
            1,
            "IAI",
            "XTY",
            "IBI",
            'I',
            IRON,
            'A',
            top,
            'X',
            left,
            'Y',
            right,
            'T',
            Content.item("transistor"),
            'B',
            Content.item("circuit_board"));
    }

    private static void memory(String id, Object part) {
        shaped(id, 2, "PTP", "BBB", 'P', part, 'T', Content.item("transistor"), 'B', Content.item("circuit_board"));
    }

    private static void storage(String id, Object top, Object bottom) {
        shaped(
            id,
            1,
            "ATA",
            "CBC",
            'A',
            top,
            'C',
            bottom,
            'T',
            Content.item("transistor"),
            'B',
            Content.item("circuit_board"));
    }

    private static void card(String id, Object part) {
        shaped(
            id,
            1,
            "CPX",
            " B ",
            'C',
            COPPER,
            'P',
            part,
            'X',
            Content.item("bus_interface"),
            'B',
            Content.item("circuit_board"));
    }

    private static void module(String id, Object part) {
        shaped(
            id,
            1,
            "TPC",
            " B ",
            'T',
            Content.item("transistor"),
            'P',
            part,
            'C',
            COPPER,
            'B',
            Content.item("circuit_board"));
    }

    private static void media(String id, String tool, String image) {
        ItemStack output = image.isEmpty() ? Content.stack(id) : Content.imaged(id, image);
        MediaRecipe recipe = new MediaRecipe(output, Content.item(tool), image);
        MEDIA.add(recipe);
        GameRegistry.addRecipe(recipe);
        VARIANTS.add(recipe);
    }
}
