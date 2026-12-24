/* SPDX-License-Identifier: MIT */

package li.cil.oc2.item;

import java.util.List;
import java.util.Locale;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.Content;
import li.cil.oc2.OC2;
import li.cil.oc2.bus.BusCable;
import li.cil.oc2.ethernet.NetworkDevices;
import li.cil.oc2.media.MediaImages;
import li.cil.oc2.net.DisplayConfig;
import li.cil.oc2.recipe.Recipes;
import li.cil.oc2.robot.RobotEntity;
import li.cil.oc2.serial.SerialDevices;
import li.cil.oc2.storage.MediaState;

public class HardwareItem extends Item {

    private final String kind;
    private final String layers;
    private IIcon tint;

    public HardwareItem(String kind) {
        this.kind = kind;
        layers = Content.media(kind) ? (kind.startsWith("hard_drive_") ? "hard_drive" : kind) : "";
        setUnlocalizedName("oc2." + kind);
        setTextureName("oc2:" + kind);
        setCreativeTab(Content.TAB);
        if (!layers.isEmpty() || kind.startsWith("cpu_")
            || kind.endsWith("_card")
            || kind.endsWith("_module")
            || "wrench".equals(kind)
            || "robot".equals(kind)
            || "manual".equals(kind)) setMaxStackSize(1);
    }

    public String kind() {
        return kind;
    }

    @Override
    public boolean hasContainerItem(ItemStack stack) {
        return Content.craftingTool(kind);
    }

    @Override
    public ItemStack getContainerItem(ItemStack stack) {
        if (!hasContainerItem(stack)) return null;
        ItemStack tool = stack.copy();
        tool.stackSize = 1;
        return tool;
    }

    @Override
    public boolean doesContainerItemLeaveCraftingGrid(ItemStack stack) {
        return false;
    }

    @Override
    public boolean doesSneakBypassUse(World world, int x, int y, int z, EntityPlayer player) {
        return "wrench".equals(kind) || "network_cable".equals(kind) || "bus_interface".equals(kind);
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if ("manual".equals(kind)) {
            if (world.isRemote) OC2.PROXY.manual("");
        } else if (!SerialDevices.use(stack, player)) NetworkDevices.use(stack, player);
        return stack;
    }

    @Override
    public boolean onItemUseFirst(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        if (!"manual".equals(kind) || !world.isRemote) return false;
        OC2.PROXY.manual(Content.id(world.getBlock(x, y, z)));
        return true;
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        return switch (kind) {
            case "robot" -> RobotEntity.place(stack, player, world, x, y, z, side);
            case "bus_interface" -> BusCable.useInterface(stack, player, world, x, y, z, side, hitX, hitY, hitZ);
            default -> false;
        };
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister register) {
        if (layers.isEmpty()) {
            super.registerIcons(register);
        } else {
            itemIcon = register.registerIcon("oc2:" + layers + "_base");
            tint = register.registerIcon("oc2:" + layers + "_tint");
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public boolean requiresMultipleRenderPasses() {
        return !layers.isEmpty();
    }

    @Override
    public int getRenderPasses(int metadata) {
        return layers.isEmpty() ? 1 : 2;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getIconFromDamageForRenderPass(int damage, int pass) {
        return pass == 1 && tint != null ? tint : itemIcon;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public int getColorFromItemStack(ItemStack stack, int pass) {
        if (pass != 1 || layers.isEmpty()) return 0xFFFFFF;
        return mediaTint(kind, MediaImages.describe(Content.image(stack)));
    }

    /** Shared with drive descriptions so a visible disk never needs to send its stack to the client. */
    public static int mediaTint(String kind, MediaImages.Descriptor info) {
        if (info != null && !info.color.isEmpty()) {
            int color = switch (info.color) {
                case "white" -> 0xF9FFFE;
                case "orange" -> 0xF9801D;
                case "magenta" -> 0xC74EBD;
                case "light_blue" -> 0x3AB3DA;
                case "yellow" -> 0xFED83D;
                case "lime" -> 0x80C71F;
                case "pink" -> 0xF38BAA;
                case "gray" -> 0x474F52;
                case "light_gray" -> 0x9D9D97;
                case "cyan" -> 0x169C9C;
                case "purple" -> 0x8932B8;
                case "blue" -> 0x3C44AA;
                case "brown" -> 0xA06540;
                case "green" -> 0x5E7C16;
                case "red" -> 0xB02E26;
                case "black" -> 0x1D1D21;
                default -> -1;
            };
            if (color != -1) return color;
        }
        return switch (kind) {
            case "hard_drive_medium" -> 0x5E7C16;
            case "hard_drive_large" -> 0x169C9C;
            case "floppy" -> 0xA06540;
            case "flash_memory" -> 0x77B294;
            default -> 0x9D9D97;
        };
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void getSubItems(Item item, CreativeTabs tab, List<ItemStack> items) {
        super.getSubItems(item, tab, items);
        switch (kind) {
            case "robot" -> {
                if (Recipes.clientComputerAvailable(false, Recipes.clientLinuxAvailable())) {
                    items.add(RobotEntity.preconfigured());
                }
            }
            case "hard_drive_small" -> {
                if (MediaImages.available("hdd/openos2")) items.add(Content.imaged(kind, "hdd/openos2"));
            }
            case "hard_drive_large" -> {
                if (Recipes.clientLinuxAvailable()) items.add(Content.imaged(kind, "hdd/sedna"));
            }
            case "flash_memory" -> {
                if (MediaImages.available("flash/riscv")) items.add(Content.imaged(kind, "flash/riscv"));
                if (MediaImages.available("flash/z80")) items.add(Content.imaged(kind, "flash/z80"));
            }
            case "floppy" -> {
                if (MediaImages.available("floppy/cpm")) items.add(Content.imaged(kind, "floppy/cpm"));
            }
        }
        if (layers.isEmpty()) return;
        for (MediaImages.Descriptor image : MediaImages.customImages()) {
            if (image.builtin) continue;
            String selected = switch (image.medium) {
                case "flash" -> "flash_memory";
                case "floppy" -> "floppy";
                case "hdd" -> image.size <= DisplayConfig.capacity("hard_drive_small") ? "hard_drive_small"
                    : image.size <= DisplayConfig.capacity("hard_drive_medium") ? "hard_drive_medium"
                        : "hard_drive_large";
                default -> "";
            };
            if (kind.equals(selected)) items.add(Content.imaged(kind, image.id));
        }
    }

    @Override
    public String getItemStackDisplayName(ItemStack stack) {
        if ("robot".equals(kind) && stack.hasTagCompound()
            && stack.getTagCompound()
                .hasKey("Robot", 10)
            && stack.getTagCompound()
                .getCompoundTag("Robot")
                .getBoolean("Preconfigured")) {
            return StatCollector.translateToLocal("item.oc2.robot.preconfigured");
        }
        // Both the modern bare keys and Forge's .name keys exist: avoid translating a translated key twice.
        String result = StatCollector.translateToLocal(getUnlocalizedName(stack) + ".name");
        int size = DisplayConfig.capacity(stack);
        if (size > 0) {
            MediaImages.Descriptor info = MediaImages.describe(Content.image(stack));
            result += " (" + (size % 1048576 == 0 ? (size / 1048576) + " MiB"
                : size % 1024 == 0 ? (size / 1024) + " KiB" : size + " B") + ")";
            if (info != null) result += " — " + info.name;
        }
        return result;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> lines, boolean advanced) {
        lines.add(StatCollector.translateToLocal("item.oc2." + kind + ".desc"));
        if (kind.startsWith("cpu_")) {
            int frequency = DisplayConfig.frequency(stack);
            lines.add(String.format(Locale.ROOT, "%,d Hz", frequency));
        }
        if ("robot".equals(kind)) {
            int capacity = DisplayConfig.robotCapacity();
            lines.add(
                StatCollector.translateToLocalFormatted(
                    "tooltip.oc2.energy",
                    RobotEntity.itemEnergy(stack, capacity) + " / " + capacity + " RF"));
            ItemStack tool = RobotEntity.itemTool(stack);
            if (tool != null && !"robot".equals(Content.id(tool))) {
                lines
                    .add(StatCollector.translateToLocalFormatted("tooltip.oc2.robot_tool", Content.hardwareName(tool)));
            }
            for (ItemStack part : RobotEntity.itemHardware(stack)) {
                if (part != null && !"robot".equals(Content.id(part))) lines.add("  " + Content.hardwareName(part));
            }
        }
        if (!layers.isEmpty()) {
            String image = Content.image(stack);
            if ("hdd/sedna".equals(image) && !Recipes.clientLinuxAvailable()) {
                lines.add(StatCollector.translateToLocal("tooltip.oc2.linux_unavailable"));
            } else if (!image.isEmpty() && MediaImages.describe(image) == null) {
                lines.add(StatCollector.translateToLocalFormatted("tooltip.oc2.unknown_image", image));
            }
            if (MediaState.needsRepair(stack)) {
                String warning = MediaState.corrupted(stack) ? "tooltip.oc2.data_corrupted"
                    : "tooltip.oc2.data_inconsistent";
                lines.add(StatCollector.translateToLocal(warning));
                lines.add(StatCollector.translateToLocal(warning + ".hint"));
            }
        }
        int cost = DisplayConfig.itemCost(stack);
        if (cost > 0) lines.add(StatCollector.translateToLocalFormatted("tooltip.oc2.energyConsumption", cost + " RF"));
        String serial = SerialDevices.tooltip(stack);
        if (!serial.isEmpty()) lines.add(serial);
        String network = NetworkDevices.tooltip(stack);
        if (!network.isEmpty()) lines.add(network);
    }
}
