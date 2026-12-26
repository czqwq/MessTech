package com.refinedmods.refinedstorage.legacy.render;

import java.util.Arrays;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.util.IIcon;
import net.minecraftforge.common.util.ForgeDirection;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * Texture assignments from the RS2 ModelProviders. One stitched set per block, shared by world and inventory.
 * The sixteen powered states use wool metadata. The other states are independent of the chosen dye.
 */
@SideOnly(Side.CLIENT)
final class RSMaterials {

    static final int OFF = 16, NEARLY_OFF = 17, NEARLY_ON = 18, ERROR = 19;
    private static final String[] DYES = { "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
        "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black" };

    final Face[] body;
    final Face[] cable;
    final Face[] disk;
    final Face[] fluidDisk;
    final Face[] led;
    final IIcon particle;

    RSMaterials(IIconRegister register, String id) {
        Atlas atlas = new Atlas(register);
        body = atlas.body(id);
        cable = RSContent.isCableLike(id) ? new Face[] { atlas.cable() } : null;
        if (RSContent.isPortable(id) || id.equals("disk_drive") || id.equals("disk_interface")) {
            disk = new Face[] { atlas.plain("disk/disk") };
            fluidDisk = new Face[] { atlas.plain("disk/fluid_disk") };
            led = new Face[] { new Face(null) };
            IIcon lights = atlas.icon("disk/leds");
            Arrays.fill(led[0].glow, lights);
            led[0].glow[OFF] = null;
            led[0].base[OFF] = lights;
        } else {
            disk = fluidDisk = led = null;
        }
        particle = body[body.length == 6 ? ForgeDirection.NORTH.ordinal() : 0].base[OFF];
    }

    IIcon icon(int angle, int side, int state) {
        if (body.length != 6) return particle;
        Face face = body[RSMesh.localFace(angle, side)];
        // A single sprite cannot represent two atlas layers. Use a solid face for particles and external renderers.
        return face.glow[state] == null ? face.base[state] : face.base[OFF];
    }

    static final class Face {

        final IIcon[] base = new IIcon[20];
        final IIcon[] glow = new IIcon[20];

        Face(IIcon sprite) {
            Arrays.fill(base, sprite);
        }
    }

    private static final class Atlas {

        private final IIconRegister register;

        Atlas(IIconRegister register) {
            this.register = register;
        }

        private IIcon icon(String name) {
            return register.registerIcon(RefinedStorage.MODID + ":" + name);
        }

        private Face plain(String name) {
            return new Face(icon(name));
        }

        private Face toggle(String active, String inactive) {
            Face face = plain(active);
            face.base[OFF] = icon(inactive);
            return face;
        }

        private Face colored(String path) {
            Face face = toggle(path + "_base", path + "_inactive");
            for (int color = 0; color < DYES.length; ++color) {
                face.glow[color] = icon(path + "_" + DYES[color] + "_glow");
            }
            return face;
        }

        private Face cable() {
            Face face = new Face(null);
            for (int color = 0; color < DYES.length; ++color) {
                face.base[color] = icon("cable/" + DYES[color]);
            }
            return face;
        }

        private Face[] body(String id) {
            return switch (id) {
                case "controller", "creative_controller" -> {
                    Face face = colored("controller/all");
                    face.base[NEARLY_ON] = icon("controller/all_nearly_on");
                    face.base[NEARLY_OFF] = icon("controller/all_nearly_off");
                    yield cube(face);
                }
                case "network_transmitter" -> {
                    Face face = colored("network_transmitter/all");
                    face.glow[ERROR] = icon("network_transmitter/all_error_glow");
                    yield cube(face);
                }
                case "network_receiver" -> cube(colored("network_receiver/all"));
                case "interface", "exposer" -> cube(toggle(id + "/active", id + "/inactive"));
                case "machine_casing" -> {
                    Face end = plain("machine_casing/end");
                    yield column(end, end, plain("machine_casing/side"));
                }
                case "relay" -> {
                    Face[] sides = cube(colored("relay/in"));
                    sides[ForgeDirection.NORTH.ordinal()] = colored("relay/out");
                    yield sides;
                }
                case "autocrafter" -> column(plain("bottom"), colored("autocrafter/top"), colored("autocrafter/side"));
                case "security_manager" -> new Face[] { plain("bottom"), colored(id + "/top"), colored(id + "/front"),
                    colored(id + "/back"), colored(id + "/left"), colored(id + "/right") };
                case "disk_drive", "storage_monitor" -> directional(id, plain(id + "/front"));
                case "disk_interface", "grid", "crafting_grid", "pattern_grid", "autocrafter_manager", "autocrafting_monitor" -> directional(
                    id,
                    colored(id + "/front"));
                case "cable", "importer", "exporter", "external_storage" -> new Face[] { plain("cable/part_border") };
                case "constructor", "destructor" -> {
                    Face front = toggle(id + "/front_base", id + "/front_inactive");
                    Arrays.fill(front.glow, 0, DYES.length, icon(id + "/front_active_glow"));
                    yield new Face[] { plain("cable/part_border"), front };
                }
                case "wireless_transmitter" -> new Face[] { colored("wireless_transmitter/torch") };
                case "detector" -> {
                    Face torch = new Face(null);
                    torch.base[OFF] = icon("detector/torch_inactive");
                    for (int color = 0; color < DYES.length; ++color) {
                        torch.glow[color] = icon("detector/torch_" + DYES[color]);
                    }
                    yield new Face[] { plain("detector/side"), plain("detector/bottom"), plain("detector/top"), torch };
                }
                case "portable_grid", "creative_portable_grid" -> {
                    Face[] textures = new Face[8];
                    for (int i = 0; i < textures.length; ++i) {
                        textures[i] = plain("portable_grid/portable_grid_" + (i + 1));
                    }
                    textures[1].base[OFF] = icon("portable_grid/portable_grid_2_inactive");
                    yield textures;
                }
                default -> cube(plain(id));
            };
        }

        private Face[] directional(String id, Face front) {
            Face left = plain(id + "/left");
            Face right = plain(id + "/right");
            boolean monitor = id.equals("storage_monitor");
            return new Face[] { plain("bottom"), plain(id + "/top"), front, plain(id + "/back"), monitor ? right : left,
                monitor ? left : right };
        }

        private static Face[] column(Face bottom, Face top, Face side) {
            return new Face[] { bottom, top, side, side, side, side };
        }

        private static Face[] cube(Face face) {
            return column(face, face, face);
        }
    }
}
