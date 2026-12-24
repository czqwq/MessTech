package com.refinedmods.refinedstorage.legacy.matrix;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.FluidStack;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.craft.RSPattern;
import com.refinedmods.refinedstorage.legacy.wireless.RSWirelessKeys;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * Matrix inset shared by both grid layouts. All public coordinates are GUI-relative. Its three
 * trays and control sprites are packed from the RS crafting_grid and pattern_grid artwork.
 */
@SideOnly(Side.CLIENT)
public final class MatrixView extends Gui {

    private static final ResourceLocation ATLAS = new ResourceLocation(
        RefinedStorage.MODID,
        "textures/gui/matrix/matrix.png");
    private static final MatrixView GUI = new MatrixView();
    private static final int PAGES = MatrixDraft.SIDE / MatrixDraft.CRAFT;
    private static final int WIDTH = 162;
    private static final int HEIGHT = 54;

    private MatrixView() {}

    private static int top(GridMatrix matrix) {
        return matrix.y + matrix.menu.offset;
    }

    private static boolean inside(int x, int y, int left, int top, int width, int height) {
        return x >= left && y >= top && x < left + width && y < top + height;
    }

    private static int cell(GridMatrix matrix, int x, int y) {
        if (!matrix.pattern || y < 0 || y >= HEIGHT) return -1;
        int offset = matrix.draft.processing ? matrix.page * MatrixDraft.CRAFT : 0;
        if (x >= 0 && x < 54) return offset + (y / 18) * 3 + x / 18;
        if (matrix.draft.processing && x >= 72 && x < 126) {
            return MatrixDraft.SIDE + offset + (y / 18) * 3 + (x - 72) / 18;
        }
        return -1;
    }

    private static boolean preview(GridMatrix matrix, int x, int y) {
        return !matrix.draft.processing && inside(x, y, matrix.pattern ? 84 : 122, 14, 26, 26);
    }

    private static boolean arrow(GridMatrix matrix, int x, int y) {
        return matrix.pattern && inside(x, y, 54, 17, matrix.draft.processing ? 18 : 30, 20);
    }

    public static RSKey resource(GridMatrix matrix, int mouseX, int mouseY) {
        if (matrix == null || !matrix.present() || matrix.editing >= 0) return null;
        int x = mouseX - matrix.x;
        int y = mouseY - top(matrix);
        if (preview(matrix, x, y)) return RSKey.of(matrix.preview);
        ResourceAmount amount = matrix.draft.get(cell(matrix, x, y));
        return amount == null ? null : (RSKey) amount.resource();
    }

    private static boolean filtering(GridMatrix matrix, int x, int y) {
        return !matrix.pattern && matrix.preview != null
            && preview(matrix, x, y)
            && GuiScreen.isShiftKeyDown()
            && GuiScreen.isCtrlKeyDown();
    }

    public static Set<RSKey> filter(GridMatrix matrix, int mouseX, int mouseY) {
        if (matrix == null || !matrix.present() || !filtering(matrix, mouseX - matrix.x, mouseY - top(matrix))) {
            return null;
        }
        Set<RSKey> ingredients = new HashSet<>();
        for (int i = 0; i < MatrixDraft.CRAFT; i++) {
            RSKey key = RSKey.of(matrix.context.node.getStackInSlot(i));
            if (key != null) ingredients.add(key);
        }
        return ingredients;
    }

    public static boolean drop(GridMatrix matrix, int mouseX, int mouseY, RSKey key, long amount) {
        if (matrix == null || !matrix.pattern || key == null || matrix.editing >= 0) return false;
        int index = cell(matrix, mouseX - matrix.x, mouseY - top(matrix));
        if (index < 0 || key.isFluid() && !matrix.draft.processing) return false;
        NBTTagCompound payload = new NBTTagCompound();
        payload.setInteger("Index", index);
        payload.setTag("Drop", key.write());
        payload.setLong("Count", Math.max(1, amount));
        return matrix.send("cell", payload);
    }

    public static void background(GridMatrix matrix) {
        if (matrix == null || !matrix.present()) return;
        int variant = matrix.pattern ? matrix.draft.processing ? 2 : 1 : 0;
        sprite(matrix.x, top(matrix), 0, HEIGHT * variant, WIDTH, HEIGHT);
    }

    private static void sprite(int x, int y, int u, int v, int width, int height) {
        GL11.glColor4f(1, 1, 1, 1);
        Minecraft.getMinecraft()
            .getTextureManager()
            .bindTexture(ATLAS);
        GUI.drawTexturedModalRect(x, y, u, v, width, height);
    }

    public static void draw(GridMatrix matrix, int mouseX, int mouseY) {
        if (matrix == null || !matrix.present()) return;
        int x = mouseX - matrix.x;
        int y = mouseY - top(matrix);
        GL11.glPushMatrix();
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        try {
            GL11.glTranslatef(matrix.x, top(matrix), 0);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            if (!matrix.pattern) {
                smallButton(x, y, 74, 0, 48);
                smallButton(x, y, 92, 0, 55);
                if (filtering(matrix, x, y)) {
                    for (int i = 0; i < MatrixDraft.CRAFT; i++) {
                        if (matrix.context.node.getStackInSlot(i) == null) continue;
                        int left = 18 + (i % 3) * 18;
                        int slotTop = (i / 3) * 18;
                        drawRect(left, slotTop, left + 18, slotTop + 18, 0x6050dfed);
                    }
                }
            } else {
                drawPattern(matrix, x, y);
            }
            if (!matrix.draft.processing && matrix.preview != null) {
                int left = matrix.pattern ? 84 : 122;
                item(matrix.preview, left + 5, 19, true);
                if (preview(matrix, x, y)) drawRect(left + 1, 15, left + 25, 39, 0x66ffffff);
            }
            if (matrix.editing >= 0) drawEditor(matrix);
        } finally {
            GL11.glPopAttrib();
            GL11.glPopMatrix();
        }
    }

    private static void drawPattern(GridMatrix matrix, int x, int y) {
        boolean processing = matrix.draft.processing;
        int first = processing ? matrix.page * 9 : 0;
        for (int i = 0; i < 9; i++) {
            int dx = (i % 3) * 18;
            int dy = (i / 3) * 18;
            ghost(matrix.draft.get(first + i), dx, dy, x, y);
            if (processing) ghost(matrix.draft.get(first + i + MatrixDraft.SIDE), dx + 72, dy, x, y);
        }
        int fuzzy = matrix.draft.fuzzy ? 1 : 0;
        if (arrow(matrix, x, y)) drawRect(54, 17, processing ? 72 : 84, 37, 0x66ffffff);
        if (processing) sprite(56, 22, 44 + 14 * fuzzy, 178, 14, 11);
        else sprite(58, 20, 22 * fuzzy, 178, 22, 15);

        if (inside(x, y, 126, 0, 18, 18)) drawRect(126, 0, 144, 18, 0x66ffffff);
        item(new ItemStack(processing ? Blocks.furnace : Blocks.crafting_table), 127, 1, false);
        smallButton(x, y, 126, 36, 62);
        if (processing) {
            drawRect(127, 19, 143, 35, inside(x, y, 126, 18, 18, 18) ? 0xff526487 : 0xff616161);
            smallText((matrix.page + 1) + "/" + PAGES, 141, 24);
        }
        boolean canEncode = (processing ? matrix.draft.hasProcessingRecipe() : matrix.preview != null)
            && (matrix.context.node.getStackInSlot(0) != null || matrix.context.node.getStackInSlot(1) != null);
        int u = canEncode ? inside(x, y, 144, 18, 18, 18) ? 16 : 0 : 32;
        sprite(145, 19, u, 162, 16, 16);
    }

    private static void smallButton(int x, int y, int left, int top, int u) {
        drawRect(left + 1, top + 1, left + 17, top + 17, 0xff4b4b4b);
        drawRect(left + 2, top + 2, left + 16, top + 16, inside(x, y, left, top, 18, 18) ? 0xff899cc7 : 0xff888888);
        sprite(left + 5, top + 5, u, 162, 7, 7);
    }

    private static void item(ItemStack stack, int x, int y, boolean overlay) {
        Minecraft mc = Minecraft.getMinecraft();
        RenderItem renderer = RenderItem.getInstance();
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        RenderHelper.enableGUIStandardItemLighting();
        renderer.renderItemAndEffectIntoGUI(mc.fontRenderer, mc.getTextureManager(), stack, x, y);
        if (overlay) renderer.renderItemOverlayIntoGUI(mc.fontRenderer, mc.getTextureManager(), stack, x, y);
        RenderHelper.disableStandardItemLighting();
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glColor4f(1, 1, 1, 1);
    }

    private static void ghost(ResourceAmount value, int x, int y, int mouseX, int mouseY) {
        if (value != null) {
            RSKey key = (RSKey) value.resource();
            if (key.isFluid()) {
                FluidStack fluid = key.fluid((int) value.amount());
                IIcon icon = fluid == null ? null
                    : fluid.getFluid()
                        .getIcon(fluid);
                if (icon != null) {
                    int color = fluid.getFluid()
                        .getColor(fluid);
                    Minecraft.getMinecraft()
                        .getTextureManager()
                        .bindTexture(TextureMap.locationBlocksTexture);
                    GL11.glColor3f(((color >> 16) & 255) / 255f, ((color >> 8) & 255) / 255f, (color & 255) / 255f);
                    GUI.drawTexturedModelRectFromIcon(x + 1, y + 1, icon, 16, 16);
                    GL11.glColor4f(1, 1, 1, 1);
                }
            } else {
                item(key.item(1), x + 1, y + 1, false);
            }
            if (key.isFluid() || value.amount() > 1) {
                String label = key.isFluid() && value.amount() % 1000 == 0 ? (value.amount() / 1000) + "B"
                    : String.valueOf(value.amount());
                smallText(label, x + 17, y + 11);
            }
        }
        if (inside(mouseX, mouseY, x, y, 18, 18)) drawRect(x + 1, y + 1, x + 17, y + 17, 0x66ffffff);
    }

    private static void smallText(String value, int right, int y) {
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        int width = font.getStringWidth(value);
        float scale = Math.min(0.75f, 16f / Math.max(1, width));
        GL11.glPushMatrix();
        GL11.glTranslatef(right, y, 0);
        GL11.glScalef(scale, scale, 1f);
        font.drawStringWithShadow(value, -width, 0, 0xffffffff);
        GL11.glPopMatrix();
    }

    private static void drawEditor(GridMatrix matrix) {
        ResourceAmount value = matrix.draft.get(matrix.editing);
        if (value == null) return;
        RSKey key = (RSKey) value.resource();
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        drawRect(0, 0, 126, 54, 0xee2e3442);
        font.drawStringWithShadow(text(key.isFluid() ? "amount.fluid" : "amount.item"), 5, 4, 0xffffff);
        drawRect(4, 16, 122, 32, 0xff0f1721);
        if (matrix.selected) drawRect(6, 18, 8 + font.getStringWidth(matrix.digits), 30, 0xff27548a);
        String digits = matrix.digits + (!matrix.selected && Minecraft.getSystemTime() % 1000 < 500 ? "_" : "");
        font.drawStringWithShadow(digits, 7, 20, 0xffffff);
        String limit = "1 - " + RSPattern.limit(key);
        font.drawString(limit, 118 - font.getStringWidth(limit), 20, 0x97e6ff);
        font.drawStringWithShadow(text("apply"), 5, 38, 0x9de5ca);
        String cancel = text("cancel");
        font.drawStringWithShadow(cancel, 120 - font.getStringWidth(cancel), 38, 0xffc7ba);
    }

    public static boolean click(GridMatrix matrix, int mouseX, int mouseY, int button) {
        if (matrix == null || !matrix.present()) return false;
        int x = mouseX - matrix.x;
        int y = mouseY - top(matrix);
        if (matrix.editing >= 0) {
            if (button == 0 && inside(x, y, 0, 34, 63, 20)) submit(matrix);
            else if (!inside(x, y, 0, 0, 126, 34) || button != 0) matrix.editing = -1;
            return true;
        }
        if (!inside(x, y, 0, 0, WIDTH, HEIGHT)) return false;
        if (button == 2 && matrix.pattern && matrix.draft.processing && GuiScreen.isShiftKeyDown()) {
            int input = cell(matrix, x, y);
            ResourceAmount value = matrix.draft.get(input);
            if (input >= MatrixDraft.SIDE || value == null || ((RSKey) value.resource()).isFluid()) return false;
            NBTTagCompound payload = new NBTTagCompound();
            payload.setInteger("Index", input);
            payload.setBoolean("Reverse", GuiScreen.isCtrlKeyDown());
            matrix.send("tag", payload);
            return true;
        }
        if (button < 0 || button > 1) return false;
        if (!matrix.pattern) {
            if (preview(matrix, x, y)) {
                if (matrix.preview != null) {
                    NBTTagCompound payload = new NBTTagCompound();
                    payload.setBoolean("Quick", GuiScreen.isShiftKeyDown());
                    matrix.send("craft", payload);
                }
            } else if (inside(x, y, 74, 0, 18, 18)) matrix.send("store");
            else if (inside(x, y, 92, 0, 18, 18)) matrix.send("return");
            else return false;
            return true;
        }
        int index = cell(matrix, x, y);
        if (index >= 0) {
            ResourceAmount value = matrix.draft.get(index);
            boolean empty = matrix.context.player.inventory.getItemStack() == null;
            if (matrix.draft.processing && button == 0 && empty && value != null) {
                matrix.editing = index;
                matrix.digits = Long.toString(value.amount());
                matrix.selected = true;
            } else if (button == 1 || !empty) {
                NBTTagCompound payload = new NBTTagCompound();
                payload.setInteger("Index", index);
                payload.setBoolean("Clear", button == 1);
                payload.setBoolean("Fluid", GuiScreen.isShiftKeyDown());
                matrix.send("cell", payload);
            }
        } else if (arrow(matrix, x, y)) matrix.send("fuzzy");
        else if (inside(x, y, 126, 0, 18, 18)) matrix.send("mode");
        else if (inside(x, y, 126, 36, 18, 18)) matrix.send("clear");
        else if (inside(x, y, 144, 18, 18, 18)) matrix.send("encode");
        else if (matrix.draft.processing && inside(x, y, 126, 18, 18, 18)) {
            page(matrix, button == 0 ? 1 : -1);
        } else return false;
        return true;
    }

    private static void page(GridMatrix matrix, int direction) {
        matrix.page = Math.floorMod(matrix.page + direction, PAGES);
    }

    public static boolean wheel(GridMatrix matrix, int mouseX, int mouseY, int delta) {
        if (matrix == null || !matrix.pattern || !matrix.draft.processing || delta == 0) return false;
        if (matrix.editing >= 0) return true;
        int x = mouseX - matrix.x;
        int y = mouseY - top(matrix);
        if (!inside(x, y, 0, 0, 144, 54)) return false;
        int index = cell(matrix, x, y);
        ResourceAmount value = matrix.draft.get(index);
        if (value == null || GuiScreen.isCtrlKeyDown()) {
            page(matrix, delta > 0 ? -1 : 1);
        } else {
            RSKey key = (RSKey) value.resource();
            long step = GuiScreen.isShiftKeyDown() ? key.isFluid() ? 1000 : 10 : 1;
            long count = Math.max(1, Math.min(RSPattern.limit(key), value.amount() + (delta > 0 ? step : -step)));
            if (count != value.amount()) changeCount(matrix, index, count);
        }
        return true;
    }

    public static boolean key(GridMatrix matrix, char typed, int keyCode) {
        if (matrix == null || !matrix.present()) return false;
        if (matrix.editing < 0) {
            if (matrix.pattern) return false;
            if (keyCode == Keyboard.KEY_ESCAPE
                || keyCode == Minecraft.getMinecraft().gameSettings.keyBindInventory.getKeyCode()) {
                return matrix.requestClose();
            }
            if (RSWirelessKeys.clearToNetwork(keyCode)) matrix.send("store");
            else if (RSWirelessKeys.clearToInventory(keyCode)) matrix.send("return");
            else return false;
            return true;
        }
        if (keyCode == Keyboard.KEY_ESCAPE) matrix.editing = -1;
        else if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) submit(matrix);
        else if (keyCode == Keyboard.KEY_A && GuiScreen.isCtrlKeyDown()) matrix.selected = true;
        else if (keyCode == Keyboard.KEY_BACK || keyCode == Keyboard.KEY_DELETE) {
            if (matrix.selected) matrix.digits = "";
            else if (!matrix.digits.isEmpty()) matrix.digits = matrix.digits.substring(0, matrix.digits.length() - 1);
            matrix.selected = false;
        } else if (typed >= '0' && typed <= '9') {
            if (matrix.selected) matrix.digits = "";
            if (matrix.digits.length() < 9) matrix.digits += typed;
            matrix.selected = false;
        }
        return true;
    }

    private static void submit(GridMatrix matrix) {
        ResourceAmount value = matrix.draft.get(matrix.editing);
        if (value != null && !matrix.digits.isEmpty()) {
            long amount = Long.parseLong(matrix.digits);
            if (amount < 1 || amount > RSPattern.limit((RSKey) value.resource())) return;
            changeCount(matrix, matrix.editing, amount);
        }
        matrix.editing = -1;
    }

    private static void changeCount(GridMatrix matrix, int index, long amount) {
        NBTTagCompound payload = new NBTTagCompound();
        payload.setInteger("Index", index);
        payload.setLong("Count", amount);
        matrix.send("count", payload);
    }

    private static String text(String key) {
        return StatCollector.translateToLocal("refinedstorage.matrix." + key);
    }

    public static List<String> tooltip(GridMatrix matrix, int mouseX, int mouseY) {
        if (matrix == null || !matrix.present() || matrix.editing >= 0) return Collections.emptyList();
        int x = mouseX - matrix.x;
        int y = mouseY - top(matrix);
        if (preview(matrix, x, y) && matrix.preview != null) {
            if (filtering(matrix, x, y)) return Collections.emptyList();
            List<String> lines = stackTooltip(matrix.preview);
            if (!matrix.pattern) {
                lines.add(text("quick"));
                lines.add(text("filter"));
            }
            return lines;
        }
        if (!matrix.pattern) {
            if (inside(x, y, 74, 0, 18, 18)) return Collections.singletonList(text("store"));
            if (inside(x, y, 92, 0, 18, 18)) return Collections.singletonList(text("return"));
            return Collections.emptyList();
        }
        int index = cell(matrix, x, y);
        if (index >= 0) {
            ResourceAmount value = matrix.draft.get(index);
            List<String> lines = new ArrayList<>();
            if (value != null) {
                RSKey key = (RSKey) value.resource();
                if (key.isFluid()) lines.add(key.name() + "  " + value.amount() + " mB");
                else lines.addAll(stackTooltip(key.item((int) value.amount())));
                if (matrix.draft.processing) lines.add(text("count"));
                if (matrix.draft.processing && index < MatrixDraft.SIDE && !key.isFluid()) {
                    String tag = matrix.draft.tags[index];
                    if (tag == null || tag.isEmpty()) lines.add(text("tag.default"));
                    else if ("=".equals(tag)) lines.add(text("tag.exact"));
                    else lines.add(StatCollector.translateToLocalFormatted("refinedstorage.matrix.tag.ore", tag));
                    lines.add(text("tag.cycle"));
                }
            } else {
                lines.add(text(index >= MatrixDraft.SIDE ? "output" : "input"));
            }
            lines.add(text("ghost"));
            if (matrix.draft.processing) lines.add(text("fluid"));
            return lines;
        }
        if (arrow(matrix, x, y)) return Collections.singletonList(text(matrix.draft.fuzzy ? "fuzzy" : "exact"));
        if (inside(x, y, 126, 0, 18, 18)) {
            return Collections.singletonList(text(matrix.draft.processing ? "crafting" : "processing"));
        }
        if (inside(x, y, 126, 36, 18, 18)) return Collections.singletonList(text("clear"));
        if (inside(x, y, 144, 18, 18, 18)) return Collections.singletonList(text("encode"));
        if (matrix.draft.processing && inside(x, y, 126, 18, 18, 18)) {
            return Collections.singletonList(text("page"));
        }
        if (inside(x, y, 144, 0, 18, 18) && matrix.context.node.getStackInSlot(0) == null) {
            return Collections.singletonList(text("blank"));
        }
        if (inside(x, y, 144, 36, 18, 18) && matrix.context.node.getStackInSlot(1) == null) {
            return Collections.singletonList(text("edit"));
        }
        return Collections.emptyList();
    }

    private static List<String> stackTooltip(ItemStack stack) {
        Minecraft mc = Minecraft.getMinecraft();
        return new ArrayList<>(stack.getTooltip(mc.thePlayer, mc.gameSettings.advancedItemTooltips));
    }
}
